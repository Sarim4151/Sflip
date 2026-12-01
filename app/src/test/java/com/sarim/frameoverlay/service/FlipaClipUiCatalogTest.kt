package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipUiCatalogTest {
    @Test
    fun emptyWindowListProducesEmptyNonTruncatedSnapshot() {
        val snapshot = FlipaClipUiCatalog.scanRoots(emptyList())

        assertTrue(snapshot.controls.isEmpty())
        assertEquals(0, snapshot.visitedNodeCount)
        assertFalse(snapshot.truncated)
    }

    @Test
    fun snapshotCountsInteractiveAndUnknownControlsWithoutAndroidRuntimeObjects() {
        val interactive = FlipaClipControlDescriptor(
            key = "undo", label = "Undo", resourceId = "undo", className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/0",
            kind = FlipaClipControlKind.BUTTON, bounds = IntRect(0, 0, 80, 80),
            clickable = true, longClickable = false, checkable = false, checked = false,
            scrollable = false, enabled = true, focusable = true, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = listOf(AccessibilityActionClick),
            actionLabels = listOf("click")
        )
        val unknown = interactive.copy(
            key = "canvas", label = "Unlabelled control", resourceId = null,
            className = "android.view.View", kind = FlipaClipControlKind.UNKNOWN,
            clickable = false, focusable = false, actionIds = emptyList(), actionLabels = emptyList()
        )
        val snapshot = FlipaClipUiSnapshot(
            capturedAtEpochMs = System.currentTimeMillis(), packageName = "com.vblast.flipaclip",
            controls = listOf(interactive, unknown), visitedNodeCount = 2, truncated = false
        )

        assertEquals(1, snapshot.interactiveControlCount)
        assertEquals(1, snapshot.unknownControlCount)
        assertEquals("com.vblast.flipaclip", snapshot.packageName)
    }

    @Test
    fun toolOptionMatcherFindsOnlyVisibleEnabledActionableRequestedOption() {
        val base = FlipaClipControlDescriptor(
            key = "pencil", label = "Pencil", resourceId = null, className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/1",
            kind = FlipaClipControlKind.TOOL, bounds = IntRect(10, 20, 50, 60),
            clickable = true, longClickable = false, checkable = false, checked = false,
            scrollable = false, enabled = true, focusable = true, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = listOf(AccessibilityActionClick),
            actionLabels = listOf("click")
        )
        fun snapshot(control: FlipaClipControlDescriptor) = FlipaClipUiSnapshot(
            capturedAtEpochMs = System.currentTimeMillis(), packageName = "com.vblast.flipaclip",
            controls = listOf(control), visitedNodeCount = 1, truncated = false
        )

        assertEquals(base, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base), "pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base.copy(enabled = false)), "pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base.copy(clickable = false, actionIds = emptyList())), "pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot(base), ""))
    }

    @Test
    fun toolOptionMatcherNormalizesCaseAndSpacingButDoesNotMatchUnrelatedOptions() {
        val control = FlipaClipControlDescriptor(
            key = "soft-pencil", label = "Soft Pencil", resourceId = null, className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/1",
            kind = FlipaClipControlKind.TOOL, bounds = IntRect(10, 20, 50, 60),
            clickable = true, longClickable = false, checkable = false, checked = false,
            scrollable = false, enabled = true, focusable = true, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = listOf(AccessibilityActionClick),
            actionLabels = listOf("click")
        )
        val snapshot = FlipaClipUiSnapshot(System.currentTimeMillis(), "com.vblast.flipaclip", listOf(control), 1, false)

        assertEquals(control, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "soft pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "marker"))
    }

    @Test
    fun moreToolsMatcherRequiresUniqueEnabledLiveToolItem() {
        val smudge = control("smudge", "Smudge", true, true)
        val snapshot = FlipaClipUiSnapshot(System.currentTimeMillis(), "com.vblast.flipaclip", listOf(smudge), 1, false)
        assertEquals(smudge, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "smudge"))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "blur"))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(
            snapshot.copy(controls = listOf(smudge.copy(enabled = false))), "smudge"
        ))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(
            snapshot.copy(controls = listOf(smudge.copy(clickable = false, actionIds = emptyList()))), "smudge"
        ))
    }

    @Test
    fun moreToolsMatcherRejectsAmbiguousItemsAndFindsLiveToggle() {
        val smudgeA = control("smudge-a", "Smudge", true, true)
        val smudgeB = control("smudge-b", "Smudge Tool", true, true).copy(
            bounds = IntRect(100, 20, 150, 70)
        )
        val toggle = control("more-tools", "More Tools", true, true).copy(
            bounds = IntRect(200, 20, 250, 70),
            resourceId = "com.vblast.flipaclip:id/more_tools"
        )
        val snapshot = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(smudgeA, smudgeB, toggle), 3, false
        )
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "smudge"))
        assertEquals(toggle, FlipaClipMoreToolsMatcher.findToggle(snapshot))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToggle(
            snapshot.copy(controls = listOf(toggle.copy(enabled = false)))
        ))
    }


    @Test
    fun allActionMatchersRejectStaleTruncatedAndForeignPackageSnapshots() {
        val now = 10_000L
        val valid = control("smudge", "Smudge", true, true)
        val stale = FlipaClipUiSnapshot(now - 2_001L, "com.vblast.flipaclip", listOf(valid), 1, false)
        val truncated = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", listOf(valid), 1, true)
        val foreign = FlipaClipUiSnapshot(now, "other.package", listOf(valid), 1, false)

        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(stale, "smudge", now))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToggle(truncated, now))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(foreign, "smudge", now))
    }

    @Test
    fun actionMatchersRejectDuplicateNodesEvenWhenBoundsAreIdentical() {
        val now = System.currentTimeMillis()
        val first = control("smudge-a", "Smudge", true, true)
        val duplicate = control("smudge-b", "Smudge Tool", true, true).copy(bounds = first.bounds)
        val snapshot = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", listOf(first, duplicate), 2, false)
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "smudge", now))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "smudge", now))
    }

    private fun control(
        key: String,
        label: String,
        enabled: Boolean,
        clickable: Boolean
    ) = FlipaClipControlDescriptor(
        key = key, label = label, resourceId = null, className = "Button",
        packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/0",
        kind = FlipaClipControlKind.BUTTON, bounds = IntRect(10, 20, 60, 70),
        clickable = clickable, longClickable = false, checkable = false, checked = false,
        scrollable = false, enabled = enabled, focusable = false, focused = false,
        selected = false, editable = false, contextClickable = false, dismissable = false,
        password = false, multiline = false, actionIds = if (clickable) listOf(16) else emptyList(),
        actionLabels = if (clickable) listOf("click") else emptyList()
    )

}

private const val AccessibilityActionClick = 16

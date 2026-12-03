package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FlipaClipUiCatalogTest {

    @Test
    fun classifierRecognizesCelTimelineNodesWithoutMatchingUnrelatedWords() {
        assertEquals(
            FlipaClipControlKind.FRAME_NAVIGATION,
            FlipaClipUiCatalog.classify("Cel 3", null, "android.widget.Button", false, false)
        )
        assertEquals(
            FlipaClipControlKind.FRAME_NAVIGATION,
            FlipaClipUiCatalog.classify("", "timeline_cel_3", "android.widget.Button", false, false)
        )
        assertEquals(
            FlipaClipControlKind.BUTTON,
            FlipaClipUiCatalog.classify("Cancel", null, "android.widget.Button", false, false)
        )
    }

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
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "soft"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "pencil"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "soft pencil extra"))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "marker"))
    }

    @Test
    fun moreToolsMatcherRequiresUniqueEnabledLiveToolItem() {
        val smudge = control("smudge", "Smudge", true, true)
        val snapshot = FlipaClipUiSnapshot(System.currentTimeMillis(), "com.vblast.flipaclip", listOf(smudge), 1, false)
        assertEquals(smudge, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "smudge"))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "blur"))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(
            snapshot.copy(controls = listOf(smudge.copy(label = "Smudge Intensity"))), "smudge"
        ))
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "smudge intensity"))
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
        val duplicate = control("smudge-b", "Smudge", true, true).copy(bounds = first.bounds)
        val snapshot = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", listOf(first, duplicate), 2, false)
        assertEquals(null, FlipaClipMoreToolsMatcher.findToolItem(snapshot, "smudge", now))
        assertEquals(null, FlipaClipToolOptionMatcher.findEnabledOption(snapshot, "smudge", now))
    }

    @Test
    fun colorPickerRequiresTwoDistinctSemanticControls() {
        val wheel = control("wheel", "Color Wheel", true, true)
        val presets = control("presets", "Presets", true, true)
        val open = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(wheel, presets), 2, false
        )
        assertTrue(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(open))

        val loneColorButton = open.copy(controls = listOf(control("color", "Color", true, true)))
        assertFalse(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(loneColorButton))
        val lonePresets = open.copy(controls = listOf(presets))
        assertFalse(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(lonePresets))
    }

    @Test
    fun colorPickerEvidenceCanUseWheelAndEyedropperButNotOneCombinedControl() {
        val wheel = control("wheel", "Color Wheel", true, true)
        val dropper = control("dropper", "Eye Dropper", true, true)
        val open = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(wheel, dropper), 2, false
        )
        assertTrue(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(open))

        val combined = open.copy(controls = listOf(
            control("combined", "Color Wheel Presets", true, true)
        ))
        assertFalse(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(combined))
    }

    @Test
    fun colorPickerEvidenceRejectsStaleTruncatedAndForeignSnapshots() {
        val now = 30_000L
        val controls = listOf(
            control("wheel", "Color Wheel", true, true),
            control("presets", "Presets", true, true)
        )
        val stale = FlipaClipUiSnapshot(now - 2_001L, "com.vblast.flipaclip", controls, 2, false)
        val truncated = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", controls, 2, true)
        val foreign = FlipaClipUiSnapshot(now, "other.package", controls, 2, false)
        assertFalse(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(stale, now))
        assertFalse(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(truncated, now))
        assertFalse(FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(foreign, now))
    }

    @Test
    fun colorPickerTransitionRequiresEditorControlsToReturnToBaseline() {
        val now = System.currentTimeMillis()
        val color = control("color", "Color", true, true)
        val brush = control("brush", "Brush", true, true)
        val baseline = FlipaClipUiSnapshot(
            now, "com.vblast.flipaclip", listOf(color, brush), 2, false
        )
        val returned = baseline.copy(capturedAtEpochMs = now + 1L)
        assertTrue(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
            baseline, returned, now + 1L
        ))

        val stillOpen = returned.copy(controls = listOf(
            color, brush, control("wheel", "Color Wheel", true, true),
            control("presets", "Presets", true, true)
        ))
        assertFalse(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
            baseline, stillOpen, now + 1L
        ))
    }

    @Test
    fun colorPickerTransitionRejectsChangedOrMissingEditorControls() {
        val now = System.currentTimeMillis()
        val baseline = FlipaClipUiSnapshot(
            now, "com.vblast.flipaclip",
            listOf(control("color", "Color", true, true), control("brush", "Brush", true, true)),
            2, false
        )
        val changedColor = baseline.copy(
            capturedAtEpochMs = now + 1L,
            controls = listOf(control("color-new", "Color", true, true), control("brush", "Brush", true, true))
        )
        val missingBrush = baseline.copy(
            capturedAtEpochMs = now + 1L,
            controls = listOf(control("color", "Color", true, true))
        )
        assertFalse(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
            baseline, changedColor, now + 1L
        ))
        assertFalse(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
            baseline, missingBrush, now + 1L
        ))
    }

    @Test
    fun colorPickerTransitionRejectsStaleTruncatedAndForeignSnapshots() {
        val now = 50_000L
        val controls = listOf(
            control("color", "Color", true, true),
            control("brush", "Brush", true, true)
        )
        val baseline = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", controls, 2, false)
        val stale = baseline.copy(capturedAtEpochMs = now - 2_001L)
        val truncated = baseline.copy(capturedAtEpochMs = now, truncated = true)
        val foreign = baseline.copy(capturedAtEpochMs = now, packageName = "other.package")
        assertFalse(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
            baseline, stale, now
        ))
        assertFalse(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
            baseline, truncated, now
        ))
        assertFalse(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
            baseline, foreign, now
        ))
    }

    @Test
    fun paletteMatcherResolvesOnlyUniqueFreshEnabledSemanticSwatches() {
        val black = control("palette-black", "Black", true, true).copy(kind = FlipaClipControlKind.COLOR)
        val snapshot = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(black), 1, false
        )
        assertEquals(black, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot, com.sarim.frameoverlay.model.ColorRole.OUTLINE
        ))
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot, com.sarim.frameoverlay.model.ColorRole.ACCENT
        ))
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot.copy(controls = listOf(black.copy(enabled = false))),
            com.sarim.frameoverlay.model.ColorRole.OUTLINE
        ))
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot.copy(controls = listOf(black.copy(actionIds = emptyList(), clickable = false))),
            com.sarim.frameoverlay.model.ColorRole.OUTLINE
        ))
    }

    @Test
    fun paletteMatcherRejectsNamedButtonsThatAreNotClassifiedAsColorSwatches() {
        val namedButton = control("black-button", "Black", true, true)
        val snapshot = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(namedButton), 1, false
        )
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot, com.sarim.frameoverlay.model.ColorRole.OUTLINE
        ))
    }

    @Test
    fun paletteMatcherSupportsExplicitMaterialRolesWithoutGuessingOtherColors() {
        val skin = control("skin", "Skin Tone", true, true).copy(kind = FlipaClipControlKind.COLOR)
        val fabric = control("fabric", "Fabric", true, true).copy(kind = FlipaClipControlKind.COLOR)
        val wood = control("wood", "Wood", true, true).copy(kind = FlipaClipControlKind.COLOR)
        val snapshot = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(skin, fabric, wood), 3, false
        )
        assertEquals(skin, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot, com.sarim.frameoverlay.model.ColorRole.SKIN
        ))
        assertEquals(fabric, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot, com.sarim.frameoverlay.model.ColorRole.FABRIC
        ))
        assertEquals(wood, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot, com.sarim.frameoverlay.model.ColorRole.WOOD
        ))
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            snapshot, com.sarim.frameoverlay.model.ColorRole.METAL
        ))
    }

    @Test
    fun paletteMatcherRejectsAmbiguousNamesAndDoesNotTreatFocusAsSelection() {
        val blackA = control("black-a", "Black", true, true).copy(kind = FlipaClipControlKind.COLOR)
        val blackB = control("black-b", "Near Black", true, true).copy(kind = FlipaClipControlKind.COLOR)
        val ambiguous = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(blackA, blackB), 2, false
        )
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            ambiguous, com.sarim.frameoverlay.model.ColorRole.OUTLINE
        ))
        val focusedOnly = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip",
            listOf(blackA.copy(focused = true)), 1, false
        )
        assertEquals(false, FlipaClipPaletteColorMatcher.isSelected(
            focusedOnly, com.sarim.frameoverlay.model.ColorRole.OUTLINE
        ))
        val selected = focusedOnly.copy(controls = listOf(blackA.copy(selected = true)))
        assertEquals(true, FlipaClipPaletteColorMatcher.isSelected(
            selected, com.sarim.frameoverlay.model.ColorRole.OUTLINE
        ))
    }

    @Test
    fun paletteMatcherRejectsStaleTruncatedAndForeignSnapshots() {
        val now = 20_000L
        val swatch = control("sky", "Sky Blue", true, true).copy(kind = FlipaClipControlKind.COLOR)
        val stale = FlipaClipUiSnapshot(now - 2_001L, "com.vblast.flipaclip", listOf(swatch), 1, false)
        val truncated = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", listOf(swatch), 1, true)
        val foreign = FlipaClipUiSnapshot(now, "other.package", listOf(swatch), 1, false)
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            stale, com.sarim.frameoverlay.model.ColorRole.SKY_BG, now
        ))
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            truncated, com.sarim.frameoverlay.model.ColorRole.SKY_BG, now
        ))
        assertEquals(null, FlipaClipPaletteColorMatcher.findSwatch(
            foreign, com.sarim.frameoverlay.model.ColorRole.SKY_BG, now
        ))
    }


    @Test
    fun toolOptionsClosureRequiresTheOriginalUniqueParentToReturn() {
        val now = System.currentTimeMillis()
        val baselineControl = control("brush-before", "Brush", true, true)
        val baseline = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", listOf(baselineControl), 1, false)
        val returned = FlipaClipUiSnapshot(
            now + 1L, "com.vblast.flipaclip",
            listOf(baselineControl.copy(key = "brush-after")), 1, false
        )
        assertTrue(FlipaClipToolOptionTransitionMatcher.hasReturnedToParent(
            baseline, returned, FlipaClipControlRole.BRUSH, now + 1L
        ))
    }

    @Test
    fun toolOptionsClosureRejectsMissingMovedAmbiguousStaleAndTruncatedParents() {
        val now = System.currentTimeMillis()
        val parent = control("brush", "Brush", true, true)
        val baseline = FlipaClipUiSnapshot(now, "com.vblast.flipaclip", listOf(parent), 1, false)
        fun current(vararg controls: FlipaClipControlDescriptor, truncated: Boolean = false) =
            FlipaClipUiSnapshot(now + 1L, "com.vblast.flipaclip", controls.toList(), controls.size, truncated)
        assertFalse(FlipaClipToolOptionTransitionMatcher.hasReturnedToParent(
            baseline, current(), FlipaClipControlRole.BRUSH, now + 1L
        ))
        assertFalse(FlipaClipToolOptionTransitionMatcher.hasReturnedToParent(
            baseline, current(parent.copy(bounds = IntRect(20, 20, 70, 70))),
            FlipaClipControlRole.BRUSH, now + 1L
        ))
        assertFalse(FlipaClipToolOptionTransitionMatcher.hasReturnedToParent(
            baseline, current(parent, parent.copy(key = "duplicate")),
            FlipaClipControlRole.BRUSH, now + 1L
        ))
        assertFalse(FlipaClipToolOptionTransitionMatcher.hasReturnedToParent(
            baseline, current(parent, truncated = true), FlipaClipControlRole.BRUSH, now + 1L
        ))
        assertFalse(FlipaClipToolOptionTransitionMatcher.hasReturnedToParent(
            baseline, baseline.copy(capturedAtEpochMs = now - 2_001L),
            FlipaClipControlRole.BRUSH, now
        ))
    }

    @Test
    fun moreToolsMenuStateRequiresExplicitToggleState() {
        val toggle = control("more-tools", "More Tools", true, true)
        val closed = toggle.copy(checkable = true, checked = false)
        val open = toggle.copy(checkable = true, checked = true)
        fun snapshot(node: FlipaClipControlDescriptor, at: Long = System.currentTimeMillis()) =
            FlipaClipUiSnapshot(at, "com.vblast.flipaclip", listOf(node), 1, false)

        assertEquals(FlipaClipMoreToolsMenuState.CLOSED,
            FlipaClipMoreToolsMatcher.menuState(snapshot(closed)))
        assertEquals(FlipaClipMoreToolsMenuState.OPEN,
            FlipaClipMoreToolsMatcher.menuState(snapshot(open)))
        assertEquals(FlipaClipMoreToolsMenuState.UNKNOWN,
            FlipaClipMoreToolsMatcher.menuState(snapshot(toggle)))
        assertEquals(FlipaClipMoreToolsMenuState.UNKNOWN,
            FlipaClipMoreToolsMatcher.menuState(snapshot(open).copy(truncated = true)))
        assertEquals(FlipaClipMoreToolsMenuState.UNKNOWN,
            FlipaClipMoreToolsMatcher.menuState(snapshot(open).copy(packageName = "other.package")))
        assertEquals(FlipaClipMoreToolsMenuState.UNKNOWN,
            FlipaClipMoreToolsMatcher.menuState(snapshot(open, System.currentTimeMillis() - 2_001L)))
    }

    @Test
    fun moreToolsMenuStateRejectsAmbiguousToggleEvenWhenOneIsChecked() {
        val first = control("more-tools-a", "More Tools", true, true)
            .copy(checkable = true, checked = true)
        val second = first.copy(key = "more-tools-b", bounds = IntRect(100, 20, 150, 70))
        val snapshot = FlipaClipUiSnapshot(
            System.currentTimeMillis(), "com.vblast.flipaclip", listOf(first, second), 2, false
        )
        assertEquals(FlipaClipMoreToolsMenuState.UNKNOWN,
            FlipaClipMoreToolsMatcher.menuState(snapshot))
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


    @Test fun classifiesTheObservedClassicAudioRowSeparatelyFromOtherAudioControls() {
        assertEquals(
            FlipaClipControlKind.AUDIO_TRACK,
            FlipaClipUiCatalog.classify("Audio", null, "android.view.View", false, false)
        )
        assertEquals(
            FlipaClipControlKind.AUDIO_TRACK,
            FlipaClipUiCatalog.classify("Audio Track", null, "android.view.View", false, false)
        )
        assertNotEquals(
            FlipaClipControlKind.AUDIO_TRACK,
            FlipaClipUiCatalog.classify("Add audio", null, "android.widget.Button", false, false)
        )
    }


}

private const val AccessibilityActionClick = 16


    // Bucket-threshold matcher tests live in FlipaClipBucketThresholdMatcherTest.

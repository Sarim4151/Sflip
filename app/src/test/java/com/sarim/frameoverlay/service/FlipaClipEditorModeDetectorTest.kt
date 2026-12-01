package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Test

class FlipaClipEditorModeDetectorTest {
    private fun control(label: String, bounds: IntRect, enabled: Boolean = true) =
        FlipaClipControlDescriptor(
            key = label, label = label, resourceId = null, className = "Button",
            packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/0",
            kind = FlipaClipControlKind.TOGGLE, bounds = bounds,
            clickable = true, longClickable = false, checkable = true, checked = false,
            scrollable = false, enabled = enabled, focusable = true, focused = false,
            selected = false, editable = false, contextClickable = false, dismissable = false,
            password = false, multiline = false, actionIds = listOf(16), actionLabels = listOf("click")
        )

    private fun snapshot(vararg controls: FlipaClipControlDescriptor) =
        FlipaClipUiSnapshot(1L, "com.vblast.flipaclip", controls.toList(), controls.size, false)

    private fun text(value: String, bounds: IntRect) =
        FlipaClipVisualTextDetection(value, bounds, "UNKNOWN", 0.9f, null, null)

    @Test
    fun detectsStudioWhenClassicIsTheSwitcherDestination() {
        val result = FlipaClipEditorModeDetector.detect(
            snapshot(control("Classic", IntRect(420, 35, 660, 90))),
            emptyList(), 1080, 2400
        )
        assertEquals("Studio", result)
    }

    @Test
    fun detectsClassicWhenStudioIsTheSwitcherDestinationAndCustomDrawn() {
        val result = FlipaClipEditorModeDetector.detect(
            snapshot(),
            listOf(text("Studio", IntRect(430, 40, 650, 92))),
            1080, 2400
        )
        assertEquals("Classic", result)
    }

    @Test
    fun ignoresModeWordsOutsideTopCenterAndDisabledControls() {
        assertEquals(
            "Unknown",
            FlipaClipEditorModeDetector.detect(
                snapshot(control("Classic", IntRect(30, 600, 180, 660))),
                listOf(text("Studio", IntRect(20, 500, 150, 550))),
                1080, 2400
            )
        )
        assertEquals(
            "Unknown",
            FlipaClipEditorModeDetector.detect(
                snapshot(control("Classic", IntRect(420, 35, 660, 90), enabled = false)),
                emptyList(), 1080, 2400
            )
        )
    }

    @Test
    fun rejectsAmbiguousModeLabels() {
        assertEquals(
            "Unknown",
            FlipaClipEditorModeDetector.detect(
                snapshot(),
                listOf(
                    text("Studio", IntRect(420, 35, 660, 90)),
                    text("Classic", IntRect(430, 100, 650, 150))
                ),
                1080, 2400
            )
        )
    }

    @Test
    fun conflictingAccessibilityCandidatesRemainUnknownEvenWhenOcrIsUnique() {
        assertEquals(
            "Unknown",
            FlipaClipEditorModeDetector.detect(
                snapshot(
                    control("Studio", IntRect(420, 35, 540, 90)),
                    control("Classic", IntRect(545, 35, 660, 90))
                ),
                listOf(text("Studio", IntRect(420, 35, 660, 90))),
                1080, 2400
            )
        )
    }

    @Test
    fun accessibilityAndOcrDisagreementRemainsUnknown() {
        assertEquals(
            "Unknown",
            FlipaClipEditorModeDetector.detect(
                snapshot(control("Classic", IntRect(420, 35, 660, 90))),
                listOf(text("Studio", IntRect(420, 35, 660, 90))),
                1080, 2400
            )
        )
    }

    @Test
    fun accessibilityAndOcrUseTheirOwnCoordinateSpaces() {
        assertEquals(
            "Studio",
            FlipaClipEditorModeDetector.detect(
                snapshot(control("Classic", IntRect(420, 35, 660, 90))),
                listOf(text("Classic", IntRect(112, 9, 176, 24))),
                accessibilityScreenWidth = 1080,
                accessibilityScreenHeight = 2400,
                visualScreenWidth = 288,
                visualScreenHeight = 640
            )
        )
    }

    @Test
    fun accessibilityCanDetectModeWithoutAScreenshot() {
        assertEquals(
            "Classic",
            FlipaClipEditorModeDetector.detect(
                snapshot(control("Studio", IntRect(420, 35, 660, 90))),
                emptyList(),
                accessibilityScreenWidth = 1080,
                accessibilityScreenHeight = 2400,
                visualScreenWidth = 0,
                visualScreenHeight = 0
            )
        )
    }

    @Test
    fun unknownWhenScreenshotDimensionsAreUnavailable() {
        assertEquals("Unknown", FlipaClipEditorModeDetector.detect(snapshot(), emptyList(), 0, 0))
    }
}

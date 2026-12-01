package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipEditorLayoutProfileTest {
    private fun control(label: String, left: Int = 10) = FlipaClipControlDescriptor(
        key = "$label-$left", label = label, resourceId = null, className = "Button",
        packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/$left",
        kind = FlipaClipControlKind.BUTTON, bounds = IntRect(left, 100, left + 40, 140),
        clickable = true, longClickable = false, checkable = false, checked = false,
        scrollable = false, enabled = true, focusable = true, focused = false,
        selected = false, editable = false, contextClickable = false, dismissable = false,
        password = false, multiline = false, actionIds = listOf(16), actionLabels = listOf("click")
    )

    private fun snapshot(vararg controls: FlipaClipControlDescriptor) =
        FlipaClipUiSnapshot(1L, "com.vblast.flipaclip", controls.toList(), controls.size, false)

    @Test fun createsDistinctProfilesWithoutInventingCoordinates() {
        val studio = FlipaClipEditorLayoutProfile.forMode("Studio")
        val classic = FlipaClipEditorLayoutProfile.forMode("Classic")
        assertEquals(FlipaClipEditorMode.STUDIO, studio.mode)
        assertEquals(FlipaClipEditorMode.CLASSIC, classic.mode)
        assertFalse(studio.profileId == classic.profileId)
        assertTrue(studio.requiresLiveAccessibilityForActions)
        assertTrue(classic.requiresLiveAccessibilityForActions)
    }

    @Test fun resolvesUniqueLiveControlForEitherMode() {
        for (mode in listOf("Studio", "Classic")) {
            val result = FlipaClipEditorLayoutProfile.forMode(mode)
                .resolve(FlipaClipControlRole.BRUSH, snapshot(control("Brush")))
            assertNotNull(result)
            assertEquals("Brush", result?.descriptor?.label)
        }
    }

    @Test fun refusesUnknownDisabledMissingAndAmbiguousControls() {
        val ambiguousSnapshot = snapshot(control("Brush"), control("Brush", 80))
        assertNull(FlipaClipEditorLayoutProfile.forMode("Unknown")
            .resolve(FlipaClipControlRole.BRUSH, ambiguousSnapshot))
        assertNull(FlipaClipEditorLayoutProfile.forMode("Studio")
            .resolve(FlipaClipControlRole.BRUSH, ambiguousSnapshot))
        assertNull(FlipaClipEditorLayoutProfile.forMode("Classic")
            .resolve(FlipaClipControlRole.ERASER, ambiguousSnapshot))
        val disabled = control("Brush").copy(enabled = false)
        assertNull(FlipaClipEditorLayoutProfile.forMode("Studio")
            .resolve(FlipaClipControlRole.BRUSH, snapshot(disabled)))
    }

    @Test fun rejectsPartialLabelMatchesRatherThanGuessing() {
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        assertNull(profile.resolve(FlipaClipControlRole.BRUSH, snapshot(control("Brush Settings"))))
    }
}

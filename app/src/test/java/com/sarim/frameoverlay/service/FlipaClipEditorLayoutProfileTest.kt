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

    private fun snapshot(
        vararg controls: FlipaClipControlDescriptor,
        capturedAtEpochMs: Long = System.currentTimeMillis(),
        packageName: String = "com.vblast.flipaclip",
        truncated: Boolean = false
    ) = FlipaClipUiSnapshot(capturedAtEpochMs, packageName, controls.toList(), controls.size, truncated)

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


    @Test fun rejectsStaleTruncatedForeignAndDuplicateSameBoundsSnapshots() {
        val now = 10_000L
        val brush = control("Brush")
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        assertNull(profile.resolve(FlipaClipControlRole.BRUSH,
            snapshot(brush, capturedAtEpochMs = now - 2_001L), nowEpochMs = now))
        assertNull(profile.resolve(FlipaClipControlRole.BRUSH,
            snapshot(brush, capturedAtEpochMs = now, truncated = true), nowEpochMs = now))
        assertNull(profile.resolve(FlipaClipControlRole.BRUSH,
            snapshot(brush, capturedAtEpochMs = now, packageName = "other.package"), nowEpochMs = now))
        val duplicate = brush.copy(key = "duplicate-brush")
        assertNull(profile.resolve(FlipaClipControlRole.BRUSH,
            snapshot(brush, duplicate, capturedAtEpochMs = now), nowEpochMs = now))
    }

    @Test fun rejectsPartialLabelMatchesRatherThanGuessing() {
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        assertNull(profile.resolve(FlipaClipControlRole.BRUSH, snapshot(control("Brush Settings"))))
    }
    @Test fun addFrameAndNextFrameResolveToDifferentSemanticRoles() {
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val addFrameSnapshot = snapshot(control("Add Frame"))
        val nextFrameSnapshot = snapshot(control("Next Frame"))

        assertNotNull(profile.resolve(FlipaClipControlRole.ADD_FRAME, addFrameSnapshot))
        assertNull(profile.resolve(FlipaClipControlRole.NEXT_FRAME, addFrameSnapshot))
        assertNotNull(profile.resolve(FlipaClipControlRole.NEXT_FRAME, nextFrameSnapshot))
        assertNull(profile.resolve(FlipaClipControlRole.ADD_FRAME, nextFrameSnapshot))
    }

    @Test fun resolvesDedicatedSmudgeBlurAndTransformRolesFromExactLiveLabels() {
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val cases = listOf(
            FlipaClipControlRole.SMUDGE to "Smudge",
            FlipaClipControlRole.BLUR to "Blur",
            FlipaClipControlRole.TRANSFORM to "Transform"
        )
        for ((role, label) in cases) {
            assertNotNull(profile.resolve(role, snapshot(control(label))))
            assertNull(profile.resolve(role, snapshot(control("$label Settings"))))
            assertNull(profile.resolve(role, snapshot(control(label), control(label, 90))))
        }
    }


    @Test fun smudgeAndBlurRequireUniqueSelectedLiveControls() {
        val smudge = control("Smudge").copy(selected = true)
        val blur = control("Blur").copy(checked = true)
        assertTrue(FlipaClipToolSelectionMatcher.isSelected(snapshot(smudge), FlipaClipControlRole.SMUDGE))
        assertTrue(FlipaClipToolSelectionMatcher.isSelected(snapshot(blur), FlipaClipControlRole.BLUR))
        assertFalse(FlipaClipToolSelectionMatcher.isSelected(snapshot(control("Smudge")), FlipaClipControlRole.SMUDGE))
        assertFalse(FlipaClipToolSelectionMatcher.isSelected(
            snapshot(smudge, control("Smudge", 90)), FlipaClipControlRole.SMUDGE
        ))
        assertFalse(FlipaClipToolSelectionMatcher.isSelected(
            snapshot(control("Smudge Settings").copy(selected = true)), FlipaClipControlRole.SMUDGE
        ))
    }


    @Test fun resolvesClassicFrameContextMenuItemsOnlyByExactLabels() {
        val classic = FlipaClipEditorLayoutProfile.forMode("Classic")
        val studio = FlipaClipEditorLayoutProfile.forMode("Studio")

        assertNotNull(classic.resolve(FlipaClipControlRole.SET_FRAME_DURATION, snapshot(control("Set duration"))))
        assertNotNull(classic.resolve(FlipaClipControlRole.SET_AS_BACKGROUND, snapshot(control("Set as Background"))))
        assertNotNull(classic.resolve(FlipaClipControlRole.ADD_FRAME, snapshot(control("Add frame"))))

        assertNull(classic.resolve(FlipaClipControlRole.SET_FRAME_DURATION, snapshot(control("Set duration settings"))))
        assertNull(classic.resolve(FlipaClipControlRole.SET_AS_BACKGROUND, snapshot(control("Background"))))
        assertNull(studio.resolve(FlipaClipControlRole.SET_FRAME_DURATION, snapshot(control("Set duration"))))
        assertNull(studio.resolve(FlipaClipControlRole.SET_AS_BACKGROUND, snapshot(control("Set as Background"))))
        assertNull(classic.resolve(
            FlipaClipControlRole.SET_FRAME_DURATION,
            snapshot(control("Set duration"), control("Set duration", 90))
        ))
    }


}

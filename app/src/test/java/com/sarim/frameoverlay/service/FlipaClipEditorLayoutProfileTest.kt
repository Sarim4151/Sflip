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


    @Test fun resolvesStudioTimelineContextMenuAndGroupActionsByExactLabels() {
        val studio = FlipaClipEditorLayoutProfile.forMode("Studio")
        val classic = FlipaClipEditorLayoutProfile.forMode("Classic")
        val cases = listOf(
            FlipaClipControlRole.SET_FRAME_DURATION to "Set duration",
            FlipaClipControlRole.SET_AS_THUMBNAIL to "Set as thumbnail",
            FlipaClipControlRole.GROUP_FRAMES to "Group",
            FlipaClipControlRole.UNGROUP_FRAMES to "Ungroup",
            FlipaClipControlRole.SPLIT_FRAMES to "Split",
            FlipaClipControlRole.SELECT_FRAMES to "Select"
        )
        for ((role, label) in cases) {
            assertNotNull(studio.resolve(role, snapshot(control(label))))
            assertNull(studio.resolve(role, snapshot(control("$label settings"))))
            assertNull(classic.resolve(role, snapshot(control(label))))
        }
        assertNotNull(studio.resolve(FlipaClipControlRole.ADD_FRAME, snapshot(control("Add frame"))))
        assertNotNull(classic.resolve(FlipaClipControlRole.SET_AS_BACKGROUND, snapshot(control("Set as Background"))))
        assertNull(studio.resolve(FlipaClipControlRole.SET_AS_BACKGROUND, snapshot(control("Set as Background"))))
    }

    @Test fun layerSettingsAndAddAudioResolveInBothLayouts() {
        val cases = listOf(
            FlipaClipControlRole.ADD_LAYER to "Add layer",
            FlipaClipControlRole.LAYER_RENAME to "Rename",
            FlipaClipControlRole.LAYER_LOCK to "Lock",
            FlipaClipControlRole.GUIDE_LAYER to "Guide layer",
            FlipaClipControlRole.BLEND_MODE to "Blend mode",
            FlipaClipControlRole.OPACITY to "Opacity",
            FlipaClipControlRole.ALPHA_LOCK to "Alpha lock",
            FlipaClipControlRole.CLIPPING_MASK to "Clipping mask",
            FlipaClipControlRole.PIXEL_EFFECT to "Pixel effect",
            FlipaClipControlRole.GLOW_EFFECT to "Glow effect",
            FlipaClipControlRole.ADD_AUDIO to "Add audio"
        )
        for (mode in listOf("Classic", "Studio")) {
            val profile = FlipaClipEditorLayoutProfile.forMode(mode)
            for ((role, label) in cases) {
                assertNotNull("$mode should resolve $label", profile.resolve(role, snapshot(control(label))))
            }
        }
    }

    @Test fun audioTrackIsStudioTimelineOnlyAndUsesAnExactLabel() {
        val studio = FlipaClipEditorLayoutProfile.forMode("Studio")
        val classic = FlipaClipEditorLayoutProfile.forMode("Classic")
        val audio = control("Audio").copy(kind = FlipaClipControlKind.AUDIO_TRACK)
        assertNotNull(studio.resolve(FlipaClipControlRole.AUDIO_TRACK, snapshot(audio)))
        assertNull(classic.resolve(FlipaClipControlRole.AUDIO_TRACK, snapshot(audio)))
        assertNull(studio.resolve(FlipaClipControlRole.AUDIO_TRACK, snapshot(control("Audio Track Settings"))))
    }

    @Test fun lassoAndTimelineSelectAreDistinctRoles() {
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val lasso = snapshot(control("Lasso"))
        val timelineSelect = snapshot(control("Select"))
        assertNotNull(profile.resolve(FlipaClipControlRole.LASSO, lasso))
        assertNull(profile.resolve(FlipaClipControlRole.SELECT_FRAMES, lasso))
        assertNotNull(profile.resolve(FlipaClipControlRole.SELECT_FRAMES, timelineSelect))
        assertNull(profile.resolve(FlipaClipControlRole.LASSO, timelineSelect))
    }

}

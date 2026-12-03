package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipAudioTrackMatcherTest {
    private fun control(
        label: String = "Audio",
        enabled: Boolean = true,
        actions: List<Int> = listOf(AccessibilityNodeInfo.ACTION_CLICK),
        packageName: String = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE
    ) = FlipaClipControlDescriptor(
        key = "audio-$label", label = label, resourceId = "audio_track", className = "android.view.View",
        packageName = packageName, hierarchyPath = "window[0]/timeline/audio",
        kind = FlipaClipUiCatalog.classify(label, null, "android.view.View", false, false),
        bounds = IntRect(10, 100, 300, 150), clickable = true, longClickable = false,
        checkable = true, checked = false, scrollable = false, enabled = enabled,
        focusable = true, focused = false, selected = false, editable = false,
        contextClickable = false, dismissable = false, password = false, multiline = false,
        actionIds = actions, actionLabels = listOf("click")
    )

    private fun snapshot(
        vararg controls: FlipaClipControlDescriptor,
        at: Long = System.currentTimeMillis(),
        truncated: Boolean = false,
        packageName: String = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE
    ) = FlipaClipUiSnapshot(at, packageName, controls.toList(), controls.size, truncated)

    @Test fun findsOnlyAnExactEnabledActionableAudioTrackRow() {
        val audio = control()
        assertEquals(audio, FlipaClipAudioTrackMatcher.findTrack(snapshot(audio)))
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(control("Audio settings"))))
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(control("Audio", enabled = false))))
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(control("Audio", actions = emptyList()))))
    }

    @Test fun rejectsAmbiguousForeignStaleAndTruncatedAudioRows() {
        val audio = control()
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(audio, audio.copy(key = "duplicate"))))
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(control(packageName = "other.package"))))
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(audio, at = 10_000L), nowEpochMs = 12_001L))
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(audio, truncated = true)))
        assertNull(FlipaClipAudioTrackMatcher.findTrack(snapshot(audio, packageName = "other.package")))
    }

    @Test fun readsExplicitSelectedOrCheckedStateOnly() {
        val selected = control().copy(selected = true)
        val checked = control().copy(checked = true)
        assertTrue(FlipaClipAudioTrackMatcher.isSelected(snapshot(selected)))
        assertTrue(FlipaClipAudioTrackMatcher.isSelected(snapshot(checked)))
        assertFalse(FlipaClipAudioTrackMatcher.isSelected(snapshot(control())))
    }

    @Test fun resolvesAddAudioFromBothLayoutsButAudioTrackOnlyFromStudio() {
        val addAudio = control("Add audio").copy(kind = FlipaClipControlKind.BUTTON)
        assertEquals(addAudio, FlipaClipAudioTrackMatcher.findAddAudio(snapshot(addAudio), "Classic"))
        assertEquals(addAudio, FlipaClipAudioTrackMatcher.findAddAudio(snapshot(addAudio), "Studio"))
        val track = control()
        assertEquals(track, FlipaClipAudioTrackMatcher.findTrack(snapshot(track)))
        assertNull(FlipaClipEditorLayoutProfile.forMode("Classic")
            .resolve(FlipaClipControlRole.AUDIO_TRACK, snapshot(track)))
    }
}

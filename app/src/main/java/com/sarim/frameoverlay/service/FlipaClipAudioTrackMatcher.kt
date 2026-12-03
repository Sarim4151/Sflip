package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo

/**
 * Read-only resolver for the Studio Audio row and the Add audio entry point.
 * It identifies controls only; it does not import, trim, move, or edit audio clips.
 */
object FlipaClipAudioTrackMatcher {
    private val trackLabels = setOf("audio", "audiotrack")

    fun findTrack(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipControlDescriptor? {
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val click = AccessibilityNodeInfo.ACTION_CLICK
        return snapshot.controls.asSequence()
            .filter { control ->
                control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                    control.kind == FlipaClipControlKind.AUDIO_TRACK &&
                    control.enabled && click in control.actionIds &&
                    normalize(control.label) in trackLabels
            }
            .singleOrNull()
    }

    fun isSelected(
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean = findTrack(snapshot, nowEpochMs)?.let { it.selected || it.checked } == true

    fun findAddAudio(
        snapshot: FlipaClipUiSnapshot,
        mode: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FlipaClipControlDescriptor? = FlipaClipEditorLayoutProfile.forMode(mode)
        .resolve(FlipaClipControlRole.ADD_AUDIO, snapshot, nowEpochMs)
        ?.descriptor

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)
}

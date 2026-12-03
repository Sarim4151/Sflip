package com.sarim.frameoverlay.parser

/** The only audio categories Sflip stages for a project: no generated speech or narration. */
enum class AudioTrackKind(val displayName: String) {
    BACKGROUND_MUSIC("Background Music"),
    SOUND_EFFECT("Sound Effect")
}

/**
 * A user-selected audio file queued for import into the native KinetiFrame project.
 * [trackIndex] is zero-based: music is fixed to lane 0; effects use lanes 1 through 5.
 */
data class AudioTrackImport(
    val uri: String,
    val displayName: String,
    val kind: AudioTrackKind,
    val trackIndex: Int,
    val startFrame: Int,
    val source: String = "User-provided",
    val license: String = "Unverified",
    val attribution: String = ""
) {
    init {
        require(uri.isNotBlank()) { "Audio URI cannot be blank" }
        require(displayName.isNotBlank()) { "Audio file name cannot be blank" }
        require(startFrame >= 0) { "Audio must start at or after frame 0" }
        require(source.isNotBlank()) { "Audio source/creator cannot be blank" }
        require(license.isNotBlank()) { "Audio licence/rights cannot be blank" }
        when (kind) {
            AudioTrackKind.BACKGROUND_MUSIC -> require(trackIndex == 0) {
                "Background music must use audio lane 1"
            }
            AudioTrackKind.SOUND_EFFECT -> require(trackIndex in 1..5) {
                "Sound effects must use audio lanes 2 through 6"
            }
        }
    }
}

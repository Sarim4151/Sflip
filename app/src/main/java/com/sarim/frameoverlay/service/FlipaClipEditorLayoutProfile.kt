package com.sarim.frameoverlay.service

/**
 * Mode-scoped semantic adapter for FlipaClip controls.
 *
 * Profiles deliberately resolve only live accessibility descriptors. OCR/icon
 * detections can inform the UI inventory but are never returned as actionable
 * controls. No screen coordinates are embedded here.
 */
enum class FlipaClipEditorMode { STUDIO, CLASSIC, UNKNOWN }

enum class FlipaClipControlRole {
    BRUSH, ERASER, FILL, LASSO, TEXT, MORE_TOOLS,
    TIMELINE, LAYER_PANEL, COLOR, BRUSH_SIZE,
    UNDO, REDO, COPY, PASTE, NEXT_FRAME, PLAYBACK
}

data class FlipaClipResolvedControl(
    val role: FlipaClipControlRole,
    val descriptor: FlipaClipControlDescriptor
)

data class FlipaClipEditorLayoutProfile(
    val mode: FlipaClipEditorMode,
    val profileId: String,
    val supportedRoles: Set<FlipaClipControlRole>,
    val requiresLiveAccessibilityForActions: Boolean = true
) {
    /**
     * Resolve a role only when exactly one enabled, actionable live node matches.
     * A duplicate/ambiguous match is a hard miss; callers must not fall back to taps.
     */
    fun resolve(
        role: FlipaClipControlRole,
        snapshot: FlipaClipUiSnapshot
    ): FlipaClipResolvedControl? {
        if (mode == FlipaClipEditorMode.UNKNOWN || role !in supportedRoles) return null
        val aliases = aliasesFor(role)
        val matches = snapshot.controls.filter { control ->
            control.enabled &&
                (control.clickable || control.actionIds.isNotEmpty()) &&
                normalize(control.label) in aliases
        }.distinctBy { it.bounds }
        val descriptor = matches.singleOrNull() ?: return null
        return FlipaClipResolvedControl(role, descriptor)
    }

    private fun aliasesFor(role: FlipaClipControlRole): Set<String> =
        COMMON_ALIASES[role].orEmpty()

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)

    companion object {
        private val COMMON_ALIASES = mapOf(
            FlipaClipControlRole.BRUSH to setOf("brush"),
            FlipaClipControlRole.ERASER to setOf("eraser"),
            FlipaClipControlRole.FILL to setOf("bucket", "fill", "fillbucket"),
            FlipaClipControlRole.LASSO to setOf("lasso", "select"),
            FlipaClipControlRole.TEXT to setOf("text", "texttool"),
            FlipaClipControlRole.MORE_TOOLS to setOf("moretools"),
            FlipaClipControlRole.TIMELINE to setOf("timeline"),
            FlipaClipControlRole.LAYER_PANEL to setOf("layers", "layerpanel"),
            FlipaClipControlRole.COLOR to setOf("color", "colour"),
            FlipaClipControlRole.BRUSH_SIZE to setOf("size", "brushsize"),
            FlipaClipControlRole.UNDO to setOf("undo"),
            FlipaClipControlRole.REDO to setOf("redo"),
            FlipaClipControlRole.COPY to setOf("copy"),
            FlipaClipControlRole.PASTE to setOf("paste"),
            FlipaClipControlRole.NEXT_FRAME to setOf("addframe", "nextframe", "newframe"),
            FlipaClipControlRole.PLAYBACK to setOf("play", "pause")
        )

        fun forMode(mode: String): FlipaClipEditorLayoutProfile = when (mode) {
            "Studio" -> FlipaClipEditorLayoutProfile(
                FlipaClipEditorMode.STUDIO, "flipaclip-studio-live-v1",
                COMMON_ALIASES.keys
            )
            "Classic" -> FlipaClipEditorLayoutProfile(
                FlipaClipEditorMode.CLASSIC, "flipaclip-classic-live-v1",
                COMMON_ALIASES.keys
            )
            else -> FlipaClipEditorLayoutProfile(
                FlipaClipEditorMode.UNKNOWN, "flipaclip-unknown-safe-v1", emptySet()
            )
        }
    }
}

package com.sarim.frameoverlay.service

/**
 * Mode-scoped semantic adapter for FlipaClip controls.
 *
 * Studio is the drawing workspace. Classic is the layer-setup workspace.
 * Profiles resolve only unique, enabled, actionable live accessibility descriptors.
 * OCR/icon detections may inform inventory, but never authorize an action.
 */
enum class FlipaClipEditorMode { STUDIO, CLASSIC, UNKNOWN }

enum class FlipaClipControlRole {
    BRUSH, ERASER, FILL, LASSO, TEXT, SMUDGE, BLUR, TRANSFORM, MORE_TOOLS,
    TIMELINE, LAYER_PANEL, COLOR, BRUSH_SIZE,
    UNDO, REDO, COPY, PASTE, ADD_FRAME, NEXT_FRAME, PLAYBACK, SET_FRAME_DURATION, SET_AS_BACKGROUND,
    ADD_LAYER, LAYER_VISIBILITY, LAYER_RENAME, LAYER_LOCK,
    GUIDE_LAYER, BLEND_MODE, OPACITY, ALPHA_LOCK, CLIPPING_MASK,
    PIXEL_EFFECT, GLOW_EFFECT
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
     * A role resolves only when exactly one enabled, actionable live node matches.
     * Duplicate or missing controls are hard misses; callers must not fall back to taps.
     */
    fun resolve(
        role: FlipaClipControlRole,
        snapshot: FlipaClipUiSnapshot,
        nowEpochMs: Long = System.currentTimeMillis(),
        maxSnapshotAgeMs: Long = FlipaClipUiSnapshotGuard.MAX_AGE_MS
    ): FlipaClipResolvedControl? {
        if (mode == FlipaClipEditorMode.UNKNOWN || role !in supportedRoles) return null
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot, nowEpochMs, maxSnapshotAgeMs)) return null
        val aliases = aliasesFor(role)
        if (aliases.isEmpty()) return null
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        val matches = snapshot.controls.filter { control ->
            control.packageName == FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE &&
                control.enabled && click in control.actionIds &&
                normalize(control.label) in aliases
        }
        // Never collapse duplicate nodes by bounds; ambiguity must remain visible.
        val descriptor = matches.singleOrNull() ?: return null
        return FlipaClipResolvedControl(role, descriptor)
    }

    private fun aliasesFor(role: FlipaClipControlRole): Set<String> =
        when (mode) {
            FlipaClipEditorMode.CLASSIC -> COMMON_ALIASES[role].orEmpty() +
                CLASSIC_LAYER_ALIASES[role].orEmpty()
            FlipaClipEditorMode.STUDIO -> COMMON_ALIASES[role].orEmpty()
            FlipaClipEditorMode.UNKNOWN -> emptySet()
        }

    private fun normalize(value: String): String =
        value.lowercase().filter(Char::isLetterOrDigit)

    companion object {
        private val DRAWING_ROLES = setOf(
            FlipaClipControlRole.BRUSH,
            FlipaClipControlRole.ERASER,
            FlipaClipControlRole.FILL,
            FlipaClipControlRole.LASSO,
            FlipaClipControlRole.TEXT,
            FlipaClipControlRole.SMUDGE,
            FlipaClipControlRole.BLUR,
            FlipaClipControlRole.TRANSFORM,
            FlipaClipControlRole.MORE_TOOLS,
            FlipaClipControlRole.TIMELINE,
            FlipaClipControlRole.LAYER_PANEL,
            FlipaClipControlRole.COLOR,
            FlipaClipControlRole.BRUSH_SIZE,
            FlipaClipControlRole.UNDO,
            FlipaClipControlRole.REDO,
            FlipaClipControlRole.COPY,
            FlipaClipControlRole.PASTE,
            FlipaClipControlRole.ADD_FRAME,
            FlipaClipControlRole.NEXT_FRAME,
            FlipaClipControlRole.PLAYBACK
        )

        private val CLASSIC_LAYER_ROLES = setOf(
            FlipaClipControlRole.ADD_LAYER,
            FlipaClipControlRole.LAYER_VISIBILITY,
            FlipaClipControlRole.LAYER_RENAME,
            FlipaClipControlRole.LAYER_LOCK,
            FlipaClipControlRole.GUIDE_LAYER,
            FlipaClipControlRole.BLEND_MODE,
            FlipaClipControlRole.OPACITY,
            FlipaClipControlRole.ALPHA_LOCK,
            FlipaClipControlRole.CLIPPING_MASK,
            FlipaClipControlRole.PIXEL_EFFECT,
            FlipaClipControlRole.GLOW_EFFECT,
            FlipaClipControlRole.SET_FRAME_DURATION,
            FlipaClipControlRole.SET_AS_BACKGROUND
        )

        private val COMMON_ALIASES = mapOf(
            FlipaClipControlRole.BRUSH to setOf("brush"),
            FlipaClipControlRole.ERASER to setOf("eraser"),
            FlipaClipControlRole.FILL to setOf("bucket", "fill", "fillbucket"),
            FlipaClipControlRole.LASSO to setOf("lasso", "select"),
            FlipaClipControlRole.TEXT to setOf("text", "texttool"),
            FlipaClipControlRole.SMUDGE to setOf("smudge"),
            FlipaClipControlRole.BLUR to setOf("blur"),
            FlipaClipControlRole.TRANSFORM to setOf("transform"),
            FlipaClipControlRole.MORE_TOOLS to setOf("moretools"),
            FlipaClipControlRole.TIMELINE to setOf("timeline"),
            FlipaClipControlRole.LAYER_PANEL to setOf("layers", "layerpanel"),
            FlipaClipControlRole.COLOR to setOf("color", "colour"),
            FlipaClipControlRole.BRUSH_SIZE to setOf("size", "brushsize"),
            FlipaClipControlRole.UNDO to setOf("undo"),
            FlipaClipControlRole.REDO to setOf("redo"),
            FlipaClipControlRole.COPY to setOf("copy"),
            FlipaClipControlRole.PASTE to setOf("paste"),
            FlipaClipControlRole.ADD_FRAME to setOf("addframe", "newframe"),
            FlipaClipControlRole.NEXT_FRAME to setOf("nextframe"),
            FlipaClipControlRole.PLAYBACK to setOf("play", "pause")
        )

        // These labels are grounded in the supplied Classic layer/settings screenshots.
        // Keep matching exact after normalization; never infer a control from nearby text.
        private val CLASSIC_LAYER_ALIASES = mapOf(
            FlipaClipControlRole.ADD_LAYER to setOf("addlayer", "newlayer"),
            FlipaClipControlRole.LAYER_VISIBILITY to setOf("visibility", "showlayer", "hidelayer"),
            FlipaClipControlRole.LAYER_RENAME to setOf("rename"),
            FlipaClipControlRole.LAYER_LOCK to setOf("lock"),
            FlipaClipControlRole.GUIDE_LAYER to setOf("guidelayer"),
            FlipaClipControlRole.BLEND_MODE to setOf("blendmode"),
            FlipaClipControlRole.OPACITY to setOf("opacity"),
            FlipaClipControlRole.ALPHA_LOCK to setOf("alphalock"),
            FlipaClipControlRole.CLIPPING_MASK to setOf("clippingmask"),
            FlipaClipControlRole.PIXEL_EFFECT to setOf("pixeleffect"),
            FlipaClipControlRole.GLOW_EFFECT to setOf("gloweffect"),
            // Context-menu labels are directly visible in the supplied Classic timeline recording.
            // These roles only identify exact controls; no action is considered verified by recognition alone.
            FlipaClipControlRole.SET_FRAME_DURATION to setOf("setduration"),
            FlipaClipControlRole.SET_AS_BACKGROUND to setOf("setasbackground")
        )

        fun forMode(mode: String): FlipaClipEditorLayoutProfile = when (mode) {
            "Studio" -> FlipaClipEditorLayoutProfile(
                FlipaClipEditorMode.STUDIO,
                "flipaclip-studio-drawing-live-v2",
                DRAWING_ROLES
            )
            "Classic" -> FlipaClipEditorLayoutProfile(
                FlipaClipEditorMode.CLASSIC,
                "flipaclip-classic-layering-live-v2",
                DRAWING_ROLES + CLASSIC_LAYER_ROLES
            )
            else -> FlipaClipEditorLayoutProfile(
                FlipaClipEditorMode.UNKNOWN,
                "flipaclip-unknown-safe-v1",
                emptySet()
            )
        }
    }
}


/** Selection is proven only by a unique, fresh, enabled tool node marked selected or checked. */
object FlipaClipToolSelectionMatcher {
    fun isSelected(
        snapshot: FlipaClipUiSnapshot,
        role: FlipaClipControlRole,
        mode: String = "Studio",
        nowEpochMs: Long = System.currentTimeMillis()
    ): Boolean = FlipaClipEditorLayoutProfile.forMode(mode)
        .resolve(role, snapshot, nowEpochMs)
        ?.descriptor
        ?.let { it.selected || it.checked } == true
}

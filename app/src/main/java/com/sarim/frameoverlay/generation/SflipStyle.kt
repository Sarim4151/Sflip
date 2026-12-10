package com.sarim.frameoverlay.generation

import android.content.Context

/**
 * The two visual generators. Both use the same story → plan → native cels pipeline; the style only
 * decides how things look: painter prompt, colour palette, line colour, surface texture and face design.
 */
enum class SflipStyle(
    val id: String,
    val displayName: String,
    val painterStyle: String,
    val painterNegative: String,
    /** 1 = full gouache pigment texture and pooled edges; lower = smoother, softer surfaces. */
    val grain: Float,
    /** 0..1 pull of every palette colour toward white (pastel). */
    val pastel: Float,
    /** Dark warm brown line instead of a deep shade of each fill. */
    val warmInk: Boolean,
    val bigEyes: Boolean,
) {
    CINEMATIC_GOUACHE(
        "cinematic-gouache", "Cinematic Gouache",
        LocalPainterModel.STYLE, LocalPainterModel.NEGATIVE, 1f, 0f, warmInk = false, bigEyes = false,
    ),
    WHIMSICAL_CARTOON(
        "whimsical-cartoon", "Whimsical Storybook Cartoon",
        "whimsical storybook cartoon, cute rounded characters, soft clean hand-drawn dark warm brown outlines, " +
            "pastel and earthy colours, gentle shading and highlights, large expressive eyes, charming fantasy storybook scene, softly textured",
        "photo, 3d render, harsh black outlines, realistic, gritty, dark, text, watermark, blurry, deformed",
        0.25f, 0.22f, warmInk = true, bigEyes = true,
    ),
    ;

    companion object {
        private const val PREFS = "sflip_style"
        fun fromId(id: String?): SflipStyle? = entries.firstOrNull { it.id == id }
        fun load(context: Context): SflipStyle =
            fromId(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("style", null)) ?: CINEMATIC_GOUACHE
        fun save(context: Context, style: SflipStyle) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("style", style.id).apply()
        }
    }
}

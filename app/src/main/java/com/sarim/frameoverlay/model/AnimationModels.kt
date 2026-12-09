package com.sarim.frameoverlay.model

import android.graphics.PointF

enum class StrokeLayer { BACKGROUND, FOREGROUND }
enum class CameraEffect { STATIC, PAN_RIGHT, PAN_LEFT, ZOOM_IN }
enum class ColorRole {
    OUTLINE, SKY_BG, GROUND_PROP, CHARACTER, ACCENT, RED, SKIN, HAIR, FABRIC,
    SHADOW, HIGHLIGHT, WOOD, METAL, WATER, FOLIAGE, STONE, DISTANT_HILL, CLOUD
}
enum class HairStyle { SPIKY_BANGS, BOB_CUT, LONG_FLOWING, PONYTAIL, SIDE_PART }
enum class OutfitStyle { TUNIC_CAPE, SCHOOL_UNIFORM, HOODIE, ARMOR }
enum class EyeStyle { STANDARD, SHARP, LARGE }
enum class AiModelProvider(val displayName: String, val defaultModel: String) {
    GEMINI("Gemini", "gemini-2.5-flash"),
    OPENAI("OpenAI", "gpt-4o-mini"),
    OPENROUTER("OpenRouter", "google/gemini-2.5-flash"),
    LOCAL_OLLAMA("Local / Self-Hosted (Ollama)", "qwen2.5:14b")
}
data class CharacterSheet(
    val id: String,
    val isFemale: Boolean = false,
    val hairStyle: HairStyle = HairStyle.SPIKY_BANGS,
    val outfitStyle: OutfitStyle = OutfitStyle.TUNIC_CAPE,
    val eyeStyle: EyeStyle = EyeStyle.STANDARD,
    val hasCape: Boolean = false,
    val headScale: Float = 1.0f,
    val torsoWidthScale: Float = 1.0f
)
data class PremadeVectorAsset(
    val id: String,
    val name: String,
    val strokes: List<NormalizedStroke>,
    val fills: List<FillTarget> = emptyList()
)
data class NormalizedStroke(
    val points: List<PointF>,
    val durationMs: Long = 200L,
    val layer: StrokeLayer = StrokeLayer.FOREGROUND,
    val colorRole: ColorRole = ColorRole.OUTLINE,
    val layerIndex: Int? = null,
    /** Stable per-part contour identifier used to bind fills 1-to-1 to their own polygon. */
    val contourId: String? = null
)
data class FillTarget(
    val point: PointF,
    val layer: StrokeLayer = StrokeLayer.FOREGROUND,
    val colorRole: ColorRole = ColorRole.CHARACTER,
    val layerIndex: Int? = null,
    /** Optional 1-to-1 link to [NormalizedStroke.contourId] preventing wrong nested-polygon fills. */
    val targetContourId: String? = null
)
data class AnimationFrame(
    val sceneIndex: Int = 0,
    val sceneTitle: String = "Scene 1",
    val backgroundStrokes: List<NormalizedStroke> = emptyList(),
    val backgroundFills: List<FillTarget> = emptyList(),
    val foregroundStrokes: List<NormalizedStroke> = emptyList(),
    val foregroundFills: List<FillTarget> = emptyList()
)
data class AnimationProject(
    val name: String,
    val fps: Int = 24,
    val frames: List<AnimationFrame>,
    /** Stable names for explicitly routed native raster layers. */
    val layerNames: Map<Int, String> = emptyMap(),
    /** Frame -> how black the screen is (0..1) for scene fades; drawn as an editable top layer. */
    val fades: Map<Int, Float> = emptyMap(),
    /** Frame -> what each face is doing ("Girl: talking, mouth open, sad face"), told to the painter so it paints faces to the script. */
    val faceNotes: Map<Int, String> = emptyMap(),
)

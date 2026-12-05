package com.sarim.frameoverlay.model

import android.graphics.PointF
import android.graphics.RectF

enum class StrokeLayer {
    BACKGROUND,
    FOREGROUND
}

enum class BackgroundMode {
    SMART_AUTO,              // Automatically uses Copy -> + -> Paste when BG or whole frame is reused
    COPY_PASTE_ENTIRE_FRAME, // Draws Frame 1 (BG + Premade), then Copy -> + -> Paste for holds/reuses
    COPY_PASTE_LAYER,        // Draws BG on Frame 1 of scene, then Copy -> + -> Paste before FG
    FIRST_FRAME_ONLY,        // Draws BG only on Frame 1 of scene
    EVERY_FRAME              // Re-draws BG on every frame
}

enum class CameraEffect {
    STATIC,
    PAN_RIGHT,
    PAN_LEFT,
    ZOOM_IN
}

enum class FlipaClipTool {
    BRUSH,
    ERASER,
    LASSO,
    BUCKET,
    TEXT,
    MORE_TOOLS,
    SMUDGE,
    BLUR,
    TRANSFORM,
    LAYER_PANEL
}

/** Transform commands act only on an already-created FlipaClip lasso selection. */
enum class FlipaClipTransformAction {
    FLIP_HORIZONTAL,
    FLIP_VERTICAL,
    DELETE_SELECTION
}

enum class ColorRole {
    OUTLINE,
    SKY_BG,
    GROUND_PROP,
    CHARACTER,
    ACCENT,
    SKIN,
    HAIR,
    FABRIC,
    SHADOW,
    HIGHLIGHT,
    WOOD,
    METAL,
    WATER,
    FOLIAGE,
    STONE
}

enum class HairStyle {
    SPIKY_BANGS,
    BOB_CUT,
    LONG_FLOWING,
    PONYTAIL,
    SIDE_PART
}

enum class OutfitStyle {
    TUNIC_CAPE,
    SCHOOL_UNIFORM,
    HOODIE,
    ARMOR
}

enum class EyeStyle {
    STANDARD,
    SHARP,
    LARGE
}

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
    /** Optional explicit 1-based FlipaClip layer index; null preserves legacy group routing. */
    val layerIndex: Int? = null,
    /** Canvas tool used for this path; non-Brush tools are never colorized as brush strokes. */
    val tool: FlipaClipTool = FlipaClipTool.BRUSH
)

data class FillTarget(
    val point: PointF,
    val layer: StrokeLayer = StrokeLayer.FOREGROUND,
    val colorRole: ColorRole = ColorRole.CHARACTER,
    /** Optional explicit 1-based FlipaClip layer index; null preserves legacy group routing. */
    val layerIndex: Int? = null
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
    val frames: List<AnimationFrame>
)

data class FlipaClipDrawConfig(
    val backgroundMode: BackgroundMode = BackgroundMode.SMART_AUTO,
    val enableBucketFill: Boolean = false,
    val enableAutoColorSwitch: Boolean = true,
    val enableTwoLayerMode: Boolean = true,
    val startFromFrame: Int = 0,
    val strokeGapMs: Long = 130L,
    val toolSwitchDelayMs: Long = 280L,
    val nextFrameDelayMs: Long = 420L,
    val strokeSpeedScale: Float = 1.0f,
    /** Optional FlipaClip tool-panel choices, keyed by their parent toolbar tool. */
    val toolOptions: Map<FlipaClipTool, String> = emptyMap(),
    /** Optional numeric Brush-panel values: stabilizer, thickness, and opacity. */
    val brushProperties: Map<String, Float> = emptyMap(),
    /** Optional 0–100 bucket threshold; requires an explicit numeric accessibility slider. */
    val bucketThresholdPercent: Float? = null,
    /** Explicit transforms for a pre-existing lasso selection; empty by default. */
    val transformActions: List<FlipaClipTransformAction> = emptyList(),
    /** Optional 1-based cel to select after the starting frame; null preserves current cel. */
    val startFromCel: Int? = null
)

/** Builds only explicitly requested tool-panel choices; blank labels never trigger a panel. */
fun buildFlipaClipToolOptions(
    brushOption: String,
    bucketOption: String,
    eraserOption: String = ""
): Map<FlipaClipTool, String> = buildMap {
    brushOption.trim().takeIf { it.isNotEmpty() }?.let { put(FlipaClipTool.BRUSH, it) }
    bucketOption.trim().takeIf { it.isNotEmpty() }?.let { put(FlipaClipTool.BUCKET, it) }
    eraserOption.trim().takeIf { it.isNotEmpty() }?.let { put(FlipaClipTool.ERASER, it) }
}

/** Parses only explicitly supplied finite Brush values; live slider ranges are checked later. */
fun buildFlipaClipBrushProperties(
    stabilizer: String,
    thickness: String,
    opacity: String
): Map<String, Float> = buildMap {
    stabilizer.trim().toFloatOrNull()?.takeIf { it.isFinite() }?.let { put("stabilizer", it) }
    thickness.trim().toFloatOrNull()?.takeIf { it.isFinite() }?.let { put("thickness", it) }
    opacity.trim().toFloatOrNull()?.takeIf { it.isFinite() }?.let { put("opacity", it) }
}

data class FlipaClipUiTargets(
    val canvasRect: RectF,
    val nextFramePlus: PointF,
    val brushTool: PointF,
    val eraserTool: PointF,
    val bucketTool: PointF,
    val moreToolsBtn: PointF,
    val smudgeTool: PointF,
    val blurTool: PointF,
    val layerButton: PointF,
    val addLayerPlus: PointF,
    val layer1Target: PointF,
    val layer2Target: PointF,
    val copyButton: PointF,
    val pasteButton: PointF,
    val undoButton: PointF,
    val brushColorBtn: PointF,
    val bucketColorBtn: PointF,
    val brushSizeBtn: PointF,
    val colorPickerCloseBtn: PointF,
    val colorSlots: Map<ColorRole, PointF>
) {
    companion object {
        fun defaultForScreen(widthPx: Float, heightPx: Float): FlipaClipUiTargets {
            val canvas = RectF(
                widthPx * 0.02f,
                heightPx * 0.383f,
                widthPx * 0.98f,
                heightPx * 0.625f
            )
            return FlipaClipUiTargets(
                canvasRect = canvas,
                nextFramePlus = PointF(widthPx * 0.72f, heightPx * 0.872f),
                brushTool = PointF(widthPx * 0.24f, heightPx * 0.135f),
                eraserTool = PointF(widthPx * 0.36f, heightPx * 0.135f),
                bucketTool = PointF(widthPx * 0.59f, heightPx * 0.135f),
                moreToolsBtn = PointF(widthPx * 0.83f, heightPx * 0.135f),
                smudgeTool = PointF(widthPx * 0.43f, heightPx * 0.230f),
                blurTool = PointF(widthPx * 0.57f, heightPx * 0.230f),
                layerButton = PointF(widthPx * 0.12f, heightPx * 0.872f),
                addLayerPlus = PointF(widthPx * 0.23f, heightPx * 0.805f),
                layer1Target = PointF(widthPx * 0.23f, heightPx * 0.745f),
                layer2Target = PointF(widthPx * 0.23f, heightPx * 0.675f),
                copyButton = PointF(widthPx * 0.36f, heightPx * 0.915f),
                pasteButton = PointF(widthPx * 0.495f, heightPx * 0.915f),
                undoButton = PointF(widthPx * 0.085f, heightPx * 0.940f),
                brushColorBtn = PointF(widthPx * 0.91f, heightPx * 0.520f),
                bucketColorBtn = PointF(widthPx * 0.91f, heightPx * 0.465f),
                brushSizeBtn = PointF(widthPx * 0.91f, heightPx * 0.465f),
                colorPickerCloseBtn = PointF(widthPx * 0.068f, heightPx * 0.082f),
                // Exact Basic swatch row from FlipaClip's fullscreen Color Picker (y = 67.2%)
                colorSlots = mapOf(
                    ColorRole.OUTLINE to PointF(widthPx * 0.08f, heightPx * 0.585f),   // Dark end of brightness bar
                    ColorRole.SKY_BG to PointF(widthPx * 0.098f, heightPx * 0.672f),   // Swatch 1 (Sky Blue)
                    ColorRole.GROUND_PROP to PointF(widthPx * 0.216f, heightPx * 0.672f), // Swatch 2 (Mint/Green)
                    ColorRole.CHARACTER to PointF(widthPx * 0.334f, heightPx * 0.672f),   // Swatch 3 (Cream/Skin)
                    ColorRole.ACCENT to PointF(widthPx * 0.570f, heightPx * 0.672f)       // Swatch 5 (Orange Accent)
                )
            )
        }
    }
}

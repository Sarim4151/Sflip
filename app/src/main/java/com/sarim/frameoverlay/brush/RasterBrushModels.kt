package com.sarim.frameoverlay.brush

import android.graphics.Rect
import com.donnclab.kinetiframe.core.document.TouchPoint

/**
 * Raster alpha-mask tip archetypes for Sflip's native dab brush engine.
 * Each archetype generates a cached bitmap alpha mask rather than flat geometric circle strokes.
 */
enum class RasterBrushTipShape {
    HARD_ROUND,
    SOFT_GAUSSIAN,
    GRAPHITE_PENCIL,
    CHARCOAL_DRY,
    INK_NIB,
    WATERCOLOR_WET,
    AIRBRUSH_GRAIN,
}

enum class RasterBrushMode {
    PAINT,
    ERASE,
    SMUDGE,
    BLUR,
}

/**
 * Immutable brush recipe defining dab spacing, tip shape, pressure/velocity dynamics,
 * stroke tapering, smudge/blur mode, and alpha-aware erasing behavior.
 */
data class RasterBrushPreset(
    val id: String,
    val name: String,
    val tipShape: RasterBrushTipShape,
    val baseSizePx: Float,
    val spacingFraction: Float = 0.2f,
    val opacity: Float = 1f,
    val flow: Float = 0.85f,
    val hardness: Float = 0.85f,
    val pressureToSize: Float = 0.5f,
    val pressureToOpacity: Float = 0.35f,
    val velocityToTaper: Float = 0.25f,
    val taperStartFraction: Float = 0.08f,
    val taperEndFraction: Float = 0.12f,
    val scatterFraction: Float = 0f,
    val sizeJitter: Float = 0f,
    val tiltToScaleX: Float = 0f,
    val grainStrength: Float = 0f,
    val grainScale: Float = 1f,
    val isEraser: Boolean = false,
    val mode: RasterBrushMode = if (isEraser) RasterBrushMode.ERASE else RasterBrushMode.PAINT,
) {
    init {
        require(id.isNotBlank()) { "Brush preset ID must not be blank." }
        require(name.isNotBlank()) { "Brush preset name must not be blank." }
        require(baseSizePx.isFinite() && baseSizePx in 1f..512f) { "baseSizePx must be in 1..512." }
        require(spacingFraction.isFinite() && spacingFraction in 0.05f..2.0f) { "spacingFraction must be in 0.05..2.0." }
        require(opacity.isFinite() && opacity in 0f..1f) { "opacity must be in 0..1." }
        require(flow.isFinite() && flow in 0.01f..1f) { "flow must be in 0.01..1." }
        require(hardness.isFinite() && hardness in 0f..1f) { "hardness must be in 0..1." }
        require(pressureToSize.isFinite() && pressureToSize in 0f..1f) { "pressureToSize must be in 0..1." }
        require(pressureToOpacity.isFinite() && pressureToOpacity in 0f..1f) { "pressureToOpacity must be in 0..1." }
        require(velocityToTaper.isFinite() && velocityToTaper in 0f..0.75f) { "velocityToTaper must be in 0..0.75." }
        require(taperStartFraction.isFinite() && taperStartFraction in 0f..0.4f) { "taperStartFraction must be in 0..0.4." }
        require(taperEndFraction.isFinite() && taperEndFraction in 0f..0.4f) { "taperEndFraction must be in 0..0.4." }
        require(scatterFraction.isFinite() && scatterFraction in 0f..1.5f) { "scatterFraction must be in 0..1.5." }
        require(sizeJitter.isFinite() && sizeJitter in 0f..0.6f) { "sizeJitter must be in 0..0.6." }
        require(tiltToScaleX.isFinite() && tiltToScaleX in 0f..2.5f) { "tiltToScaleX must be in 0..2.5." }
        require(grainStrength.isFinite() && grainStrength in 0f..1f) { "grainStrength must be in 0..1." }
        require(grainScale.isFinite() && grainScale in 0.25f..4f) { "grainScale must be in 0.25..4." }
    }
}

/** Curated default presets covering core 2D animation sketching, inking, painting, and erasing. */
object RasterBrushPresets {
    val INK_PEN = RasterBrushPreset(
        id = "sflip-ink-pen",
        name = "Ink Pen",
        tipShape = RasterBrushTipShape.INK_NIB,
        baseSizePx = 10f,
        spacingFraction = 0.14f,
        opacity = 1f,
        flow = 1f,
        hardness = 0.96f,
        pressureToSize = 0.72f,
        pressureToOpacity = 0.08f,
        velocityToTaper = 0.30f,
        taperStartFraction = 0.10f,
        taperEndFraction = 0.15f,
        tiltToScaleX = 0.35f,
    )

    val GRAPHITE_PENCIL = RasterBrushPreset(
        id = "sflip-graphite-pencil",
        name = "Graphite Pencil",
        tipShape = RasterBrushTipShape.GRAPHITE_PENCIL,
        baseSizePx = 14f,
        spacingFraction = 0.18f,
        opacity = 0.88f,
        flow = 0.65f,
        hardness = 0.72f,
        pressureToSize = 0.40f,
        pressureToOpacity = 0.65f,
        velocityToTaper = 0.18f,
        taperStartFraction = 0.06f,
        taperEndFraction = 0.10f,
        scatterFraction = 0.08f,
        sizeJitter = 0.10f,
        tiltToScaleX = 1.40f,
        grainStrength = 0.45f,
    )

    val SOFT_PAINT = RasterBrushPreset(
        id = "sflip-soft-paint",
        name = "Soft Paint",
        tipShape = RasterBrushTipShape.SOFT_GAUSSIAN,
        baseSizePx = 28f,
        spacingFraction = 0.16f,
        opacity = 0.92f,
        flow = 0.55f,
        hardness = 0.35f,
        pressureToSize = 0.45f,
        pressureToOpacity = 0.60f,
        velocityToTaper = 0.12f,
        taperStartFraction = 0.05f,
        taperEndFraction = 0.08f,
    )

    val CHARCOAL_DRY = RasterBrushPreset(
        id = "sflip-charcoal-dry",
        name = "Dry Charcoal",
        tipShape = RasterBrushTipShape.CHARCOAL_DRY,
        baseSizePx = 24f,
        spacingFraction = 0.22f,
        opacity = 0.90f,
        flow = 0.70f,
        hardness = 0.60f,
        pressureToSize = 0.50f,
        pressureToOpacity = 0.70f,
        velocityToTaper = 0.15f,
        taperStartFraction = 0.05f,
        taperEndFraction = 0.08f,
        scatterFraction = 0.20f,
        sizeJitter = 0.18f,
        tiltToScaleX = 1.80f,
        grainStrength = 0.65f,
    )

    val WATERCOLOR_WET = RasterBrushPreset(
        id = "sflip-watercolor-wet",
        name = "Watercolor Wash",
        tipShape = RasterBrushTipShape.WATERCOLOR_WET,
        baseSizePx = 32f,
        spacingFraction = 0.22f,
        opacity = 0.75f,
        flow = 0.32f,
        hardness = 0.45f,
        pressureToSize = 0.35f,
        pressureToOpacity = 0.55f,
        velocityToTaper = 0.10f,
        taperStartFraction = 0.04f,
        taperEndFraction = 0.06f,
        grainStrength = 0.30f,
    )

    val AIRBRUSH = RasterBrushPreset(
        id = "sflip-airbrush",
        name = "Grain Airbrush",
        tipShape = RasterBrushTipShape.AIRBRUSH_GRAIN,
        baseSizePx = 40f,
        spacingFraction = 0.20f,
        opacity = 0.75f,
        flow = 0.24f,
        hardness = 0.15f,
        pressureToSize = 0.25f,
        pressureToOpacity = 0.75f,
        velocityToTaper = 0.08f,
        taperStartFraction = 0.04f,
        taperEndFraction = 0.04f,
    )

    val SOFT_ERASER = RasterBrushPreset(
        id = "sflip-soft-eraser",
        name = "Soft Eraser",
        tipShape = RasterBrushTipShape.SOFT_GAUSSIAN,
        baseSizePx = 28f,
        spacingFraction = 0.16f,
        opacity = 0.65f,
        flow = 0.50f,
        hardness = 0.25f,
        pressureToSize = 0.35f,
        pressureToOpacity = 0.60f,
        velocityToTaper = 0.08f,
        taperStartFraction = 0.04f,
        taperEndFraction = 0.04f,
        isEraser = true,
    )

    val HARD_ERASER = RasterBrushPreset(
        id = "sflip-hard-eraser",
        name = "Hard Eraser",
        tipShape = RasterBrushTipShape.HARD_ROUND,
        baseSizePx = 20f,
        spacingFraction = 0.14f,
        opacity = 1f,
        flow = 1f,
        hardness = 0.94f,
        pressureToSize = 0.30f,
        pressureToOpacity = 0.15f,
        velocityToTaper = 0.05f,
        taperStartFraction = 0f,
        taperEndFraction = 0f,
        isEraser = true,
    )

    val SMUDGE_BLENDER = RasterBrushPreset(
        id = "sflip-smudge-blender",
        name = "Smudge Blender",
        tipShape = RasterBrushTipShape.SOFT_GAUSSIAN,
        baseSizePx = 24f,
        spacingFraction = 0.18f,
        opacity = 0.80f,
        flow = 0.72f,
        hardness = 0.30f,
        pressureToSize = 0.35f,
        pressureToOpacity = 0.50f,
        velocityToTaper = 0.08f,
        taperStartFraction = 0.04f,
        taperEndFraction = 0.04f,
        mode = RasterBrushMode.SMUDGE,
    )

    val SOFT_BLUR = RasterBrushPreset(
        id = "sflip-soft-blur",
        name = "Soft Blur",
        tipShape = RasterBrushTipShape.SOFT_GAUSSIAN,
        baseSizePx = 28f,
        spacingFraction = 0.25f,
        opacity = 0.85f,
        flow = 0.65f,
        hardness = 0.25f,
        pressureToSize = 0.30f,
        pressureToOpacity = 0.45f,
        velocityToTaper = 0.05f,
        taperStartFraction = 0.04f,
        taperEndFraction = 0.04f,
        mode = RasterBrushMode.BLUR,
    )

    val ALL: List<RasterBrushPreset> = listOf(
        INK_PEN,
        GRAPHITE_PENCIL,
        SOFT_PAINT,
        CHARCOAL_DRY,
        WATERCOLOR_WET,
        AIRBRUSH,
        SMUDGE_BLENDER,
        SOFT_BLUR,
        SOFT_ERASER,
        HARD_ERASER,
    )
}

/**
 * Input stream for one raster stroke.
 * [isStylus] MUST reflect real Android `MotionEvent.getToolType(...)`; when false,
 * hardware pressure is never fabricated.
 * [stabilizerStrength] in `0f..1f` enables adaptive One-Euro stroke smoothing when > 0.
 */
data class RasterStrokeInput(
    val points: List<TouchPoint>,
    val isStylus: Boolean,
    val color: Int,
    val preset: RasterBrushPreset,
    val seed: Long = points.firstOrNull()?.timestamp ?: 0L,
    val stabilizerStrength: Float = 0f,
) {
    init {
        require(stabilizerStrength.isFinite() && stabilizerStrength in 0f..1f) {
            "stabilizerStrength must be in 0..1."
        }
    }
}

/** Single deterministic dab emitted along an interpolated stroke. */
data class RasterDabPlacement(
    val x: Float,
    val y: Float,
    val diameterPx: Float,
    val dabAlpha: Int,
    val rotationDegrees: Float,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val usedTilt: Boolean = false,
)

/** Receipt describing the actual raster mutation performed by [RasterDabBrushEngine]. */
data class RasterRenderReceipt(
    val dabCount: Int,
    val dirtyBounds: Rect,
    val usedRealStylusPressure: Boolean,
    /** True only when the renderer compared destination pixels before and after this operation. */
    val pixelChangeMeasured: Boolean = false,
    /** True only when at least one destination pixel actually changed. */
    val pixelsChanged: Boolean = false,
    val changedPixelCount: Int = 0,
)

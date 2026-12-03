package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.FlipaClipDrawConfig

/**
 * Rejects invalid draw requests before the accessibility service inspects or touches FlipaClip.
 * Queue construction must never turn invalid input into an apparently successful empty run.
 */
internal object FlipaClipDrawRequestValidator {
    fun failureReason(
        frames: List<AnimationFrame>,
        config: FlipaClipDrawConfig
    ): String? {
        if (frames.isEmpty()) return "No animation frames were supplied."
        if (config.startFromFrame !in frames.indices) {
            return "Starting frame index must be between 0 and " + frames.lastIndex + "."
        }
        if (config.startFromCel != null && config.startFromCel <= 0) {
            return "Starting cel must be a 1-based positive number."
        }
        if (!config.strokeSpeedScale.isFinite() || config.strokeSpeedScale <= 0f) {
            return "Stroke speed scale must be finite and greater than 0."
        }
        if (config.strokeGapMs < 0L || config.toolSwitchDelayMs < 0L || config.nextFrameDelayMs < 0L) {
            return "FlipaClip action delays cannot be negative."
        }
        val strokes = frames.flatMap { it.backgroundStrokes + it.foregroundStrokes }
        if (strokes.any { stroke ->
                stroke.durationMs <= 0L || stroke.points.any { !it.x.isFinite() || !it.y.isFinite() }
            }) {
            return "Stroke durations must be positive and stroke coordinates must be finite."
        }
        val fills = frames.flatMap { it.backgroundFills + it.foregroundFills }
        if (fills.any { fill ->
                !fill.point.x.isFinite() || !fill.point.y.isFinite() ||
                    fill.point.x !in 0f..1f || fill.point.y !in 0f..1f
            }) {
            return "Bucket fill points must be finite and inside the normalized canvas (0..1)."
        }
        if (config.brushProperties.any { (key, value) ->
                FlipaClipBrushPropertyMatcher.Property.fromConfigKey(key) == null || !value.isFinite()
            }
        ) {
            return "Brush settings contain an unknown property or a non-finite value."
        }
        if (config.bucketThresholdPercent?.let { !it.isFinite() || it !in 0f..100f } == true) {
            return "Bucket threshold must be a finite percentage between 0 and 100."
        }
        val invalidLayer = frames.any { frame ->
            (frame.backgroundStrokes + frame.foregroundStrokes).any {
                it.layerIndex != null && it.layerIndex !in 1..128
            } || (frame.backgroundFills + frame.foregroundFills).any {
                it.layerIndex != null && it.layerIndex !in 1..128
            }
        }
        if (invalidLayer) return "An explicit FlipaClip layer index is outside the supported range 1..128."
        if (FlipaClipLayerRouting.hasExplicitLayerRouting(frames)) {
            val requiredLayers = FlipaClipLayerRouting.requiredLayerCount(frames)
            if (requiredLayers !in 1..128) {
                return "The requested FlipaClip layer count is outside the supported range 1..128."
            }
        }
        return null
    }
}

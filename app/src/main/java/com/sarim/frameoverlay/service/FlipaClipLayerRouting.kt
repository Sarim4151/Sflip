package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke

/** Resolves legacy background/foreground groups and explicit Premium layer indices. */
internal object FlipaClipLayerRouting {
    data class LayerContent(
        val strokes: List<NormalizedStroke>,
        val fills: List<FillTarget>
    )

    fun hasExplicitLayerRouting(frames: List<AnimationFrame>): Boolean = frames.any { frame ->
        (frame.backgroundStrokes + frame.foregroundStrokes).any { it.layerIndex != null } ||
            (frame.backgroundFills + frame.foregroundFills).any { it.layerIndex != null }
    }

    fun requiredLayerCount(frames: List<AnimationFrame>): Int = frames.flatMap { frame ->
        frame.backgroundStrokes.map { it.layerIndex ?: 1 } +
            frame.foregroundStrokes.map { it.layerIndex ?: 2 } +
            frame.backgroundFills.map { it.layerIndex ?: 1 } +
            frame.foregroundFills.map { it.layerIndex ?: 2 }
    }.maxOrNull() ?: 1

    fun contentForLayer(frame: AnimationFrame, layerIndex: Int): LayerContent {
        if (layerIndex !in 1..128) return LayerContent(emptyList(), emptyList())
        return LayerContent(
            strokes = frame.backgroundStrokes.filter { (it.layerIndex ?: 1) == layerIndex } +
                frame.foregroundStrokes.filter { (it.layerIndex ?: 2) == layerIndex },
            fills = frame.backgroundFills.filter { (it.layerIndex ?: 1) == layerIndex } +
                frame.foregroundFills.filter { (it.layerIndex ?: 2) == layerIndex }
        )
    }
}

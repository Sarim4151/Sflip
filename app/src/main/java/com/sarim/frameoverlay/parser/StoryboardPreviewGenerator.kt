package com.sarim.frameoverlay.parser

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.sarim.frameoverlay.model.AnimationLayerRouting
import com.sarim.frameoverlay.model.AnimationProject
import kotlin.math.roundToInt

/** One low-resolution storyboard preview frame rendered before full-HD studio import. */
data class StoryboardPreviewFrame(
    val frameIndex: Int,
    val totalFrames: Int,
    val label: String,
    val bitmap: Bitmap,
)

/**
 * Generates a lightweight storyboard thumbnail strip (default 240x135, <= 5 frames)
 * so the user can visually verify colors, composition, and motion in under a second
 * before committing to a full-resolution KinetiFrame studio import.
 *
 * A preview strip is strictly a pre-import inspection aid, never a substitute for an
 * editable native project.
 */
object StoryboardPreviewGenerator {
    fun selectSampleIndices(frameCount: Int, maxThumbnails: Int = 5): List<Int> {
        if (frameCount <= 0 || maxThumbnails <= 0) return emptyList()
        if (frameCount == 1 || maxThumbnails == 1) return listOf(0)
        val targetCount = minOf(frameCount, maxThumbnails)
        return (0 until targetCount).map { slot ->
            ((slot.toFloat() / (targetCount - 1).toFloat()) * (frameCount - 1)).roundToInt()
                .coerceIn(0, frameCount - 1)
        }.distinct()
    }

    fun renderStrip(
        project: AnimationProject,
        maxThumbnails: Int = 5,
        width: Int = 240,
        height: Int = 135,
    ): List<StoryboardPreviewFrame> {
        val indices = selectSampleIndices(project.frames.size, maxThumbnails)
        if (indices.isEmpty()) return emptyList()
        val hasExplicitLayers = AnimationLayerRouting.hasExplicitLayerRouting(project.frames)
        val layerCount = if (hasExplicitLayers) AnimationLayerRouting.requiredLayerCount(project.frames) else 0

        return indices.map { frameIndex ->
            val frame = project.frames[frameIndex]
            val composite = if (!hasExplicitLayers) {
                KinetiFrameProjectImporter.renderFrame(frame, width, height)
            } else {
                val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                out.eraseColor(Color.WHITE)
                val canvas = Canvas(out)
                for (layerIndex in 1..layerCount) {
                    val content = AnimationLayerRouting.contentForLayer(frame, layerIndex)
                    if (content.strokes.isEmpty() && content.fills.isEmpty()) continue
                    val layerBmp = KinetiFrameProjectImporter.renderLayer(frame, layerIndex, width, height)
                    try {
                        canvas.drawBitmap(layerBmp, 0f, 0f, null)
                    } finally {
                        layerBmp.recycle()
                    }
                }
                out
            }
            StoryboardPreviewFrame(
                frameIndex = frameIndex,
                totalFrames = project.frames.size,
                label = "F${frameIndex + 1}/${project.frames.size}",
                bitmap = composite,
            )
        }
    }
}

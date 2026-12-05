package com.sarim.frameoverlay.brush

import android.graphics.Rect
import com.donnclab.kinetiframe.studio.render.FrameCacheManager

/**
 * Stable, target-bound brush operation accepted by the shared Sflip raster renderer.
 *
 * This is the execution contract for manual pad strokes and future automatic virtual-brush
 * operations. The command describes authored stroke samples; it does not claim to infer anatomy
 * or generate a drawing plan.
 */
data class RasterBrushCommand(
    val commandId: String,
    val layerId: String,
    val frameIndex: Int,
    val stageWidth: Int,
    val stageHeight: Int,
    val input: RasterStrokeInput,
    val alphaLock: Boolean = false,
) {
    init {
        require(commandId.isNotBlank()) { "Brush command ID must not be blank." }
        require(layerId.isNotBlank()) { "Brush command layer ID must not be blank." }
        require(frameIndex >= 0) { "Brush command frame index must not be negative." }
        require(stageWidth in 1..8192 && stageHeight in 1..8192) {
            "Brush command stage dimensions must be in 1..8192."
        }
        require(input.points.isNotEmpty()) { "Brush command must contain at least one stroke sample." }
    }
}

/**
 * Receipt separates successful renderer completion from actual destination pixel mutation.
 * A command that finishes on transparent pixels (for example, erasing an empty area) is completed
 * but reports pixelsChanged=false.
 */
data class RasterBrushCommandReceipt(
    val commandId: String,
    val layerId: String,
    val frameIndex: Int,
    val renderCompleted: Boolean,
    val dabCount: Int,
    val dirtyBounds: Rect,
    val pixelChangeMeasured: Boolean,
    val pixelsChanged: Boolean,
    val changedPixelCount: Int,
    val usedRealStylusPressure: Boolean,
)

/**
 * Executes brush commands through RasterDabBrushEngine and FrameCacheManager.
 * The command path performs a bounded dirty-rectangle pixel comparison before reporting mutation.
 */
class RasterBrushCommandExecutor(
    private val engine: RasterDabBrushEngine = RasterDabBrushEngine(),
) {
    suspend fun execute(
        frameCache: FrameCacheManager,
        command: RasterBrushCommand,
        undoHistory: RasterUndoHistory? = null,
    ): RasterBrushCommandReceipt {
        val result = engine.renderStrokeToCel(
            frameCache = frameCache,
            layerId = command.layerId,
            frameIndex = command.frameIndex,
            stageWidth = command.stageWidth,
            stageHeight = command.stageHeight,
            input = command.input,
            alphaLock = command.alphaLock,
            undoHistory = undoHistory,
            measurePixelChanges = true,
        )
        return RasterBrushCommandReceipt(
            commandId = command.commandId,
            layerId = command.layerId,
            frameIndex = command.frameIndex,
            renderCompleted = true,
            dabCount = result.dabCount,
            dirtyBounds = Rect(result.dirtyBounds),
            pixelChangeMeasured = result.pixelChangeMeasured,
            pixelsChanged = result.pixelsChanged,
            changedPixelCount = result.changedPixelCount,
            usedRealStylusPressure = result.usedRealStylusPressure,
        )
    }

    fun release() = engine.release()
}

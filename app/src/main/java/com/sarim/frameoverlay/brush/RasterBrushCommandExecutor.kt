package com.sarim.frameoverlay.brush

import android.graphics.Rect
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import kotlinx.coroutines.ensureActive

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
 * Ordered, deterministic group of raster brush commands for one animation-stage size.
 *
 * Commands commit one at a time. This is deliberately NOT an atomic transaction: if the
 * coroutine is cancelled, commands already completed remain committed and later commands
 * are not started. Cancellation is observed between strokes, not during a synchronous stroke.
 */
data class RasterBrushCommandBatch(
    val batchId: String,
    val commands: List<RasterBrushCommand>,
) {
    init {
        require(batchId.isNotBlank()) { "Brush batch ID must not be blank." }
        require(commands.isNotEmpty()) { "Brush command batch must not be empty." }
        require(commands.size <= MAX_COMMANDS) { "Brush command batch exceeds $MAX_COMMANDS commands." }
        require(commands.map { it.commandId }.toSet().size == commands.size) {
            "Brush command IDs must be unique within a batch."
        }
        val first = commands.first()
        require(commands.all { it.stageWidth == first.stageWidth && it.stageHeight == first.stageHeight }) {
            "All commands in a batch must use the same stage dimensions."
        }
    }

    companion object {
        const val MAX_COMMANDS = 4096
    }
}

/** Ordered receipts for the commands that completed before a batch returned. */
data class RasterBrushCommandBatchReceipt(
    val batchId: String,
    val commandReceipts: List<RasterBrushCommandReceipt>,
) {
    val completedCommandCount: Int get() = commandReceipts.size
    val changedCommandCount: Int get() = commandReceipts.count { it.pixelsChanged }
}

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


    /**
     * Executes a batch in list order, checking coroutine cancellation between strokes.
     * Completed commands are already persisted; cancellation does not roll them back.
     */
    suspend fun executeBatch(
        frameCache: FrameCacheManager,
        batch: RasterBrushCommandBatch,
        undoHistory: RasterUndoHistory? = null,
    ): RasterBrushCommandBatchReceipt {
        val receipts = ArrayList<RasterBrushCommandReceipt>(batch.commands.size)
        for (command in batch.commands) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            receipts += execute(frameCache, command, undoHistory)
        }
        return RasterBrushCommandBatchReceipt(batch.batchId, receipts)
    }

    fun release() = engine.release()
}

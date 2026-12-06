package com.sarim.frameoverlay.pipeline

import android.graphics.Bitmap
import com.donnclab.kinetiframe.core.document.DrawingTool
import com.donnclab.kinetiframe.core.document.LayerType
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.donnclab.kinetiframe.presentation.studio.StudioViewModel
import com.donnclab.kinetiframe.studio.StudioIntent
import com.donnclab.kinetiframe.studio.StudioMode
import com.donnclab.kinetiframe.studio.ToolConfig
import com.donnclab.kinetiframe.studio.layersForFrame
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.security.MessageDigest

/**
 * One bounded, editable stroke destined for the visible native KinetiFrame editor.
 *
 * Coordinates are document pixels. The command deliberately identifies both frame and layer;
 * the dispatcher selects them through normal editor intents before submitting the stroke.
 */
data class NativeStudioStrokeCommand(
    val commandId: String,
    val frameIndex: Int,
    val layerId: String,
    val points: List<TouchPoint>,
    /** ARGB. */
    val color: Int,
    val sizePx: Float,
    val opacity: Float = 1f,
) {
    init {
        require(commandId.isNotBlank()) { "Stroke command ID must not be blank." }
        require(frameIndex >= 0) { "Stroke frame index must be non-negative." }
        require(layerId.isNotBlank()) { "Stroke layer ID must not be blank." }
        require(points.isNotEmpty() && points.size <= MAX_POINTS_PER_STROKE) {
            "A stroke must contain 1..$MAX_POINTS_PER_STROKE samples."
        }
        require(points.all { it.x.isFinite() && it.y.isFinite() }) {
            "Stroke coordinates must be finite."
        }
        require(sizePx.isFinite() && sizePx in 1f..512f) {
            "Brush size must be between 1 and 512 document pixels."
        }
        require(opacity.isFinite() && opacity in 0f..1f) {
            "Brush opacity must be between 0 and 1."
        }
    }

    companion object {
        const val MAX_POINTS_PER_STROKE = 4096
    }
}

/** A deliberately small batch keeps phone memory and cancellation recovery bounded. */
data class NativeStudioStrokeBatch(
    val batchId: String,
    val commands: List<NativeStudioStrokeCommand>,
) {
    init {
        require(batchId.isNotBlank()) { "Stroke batch ID must not be blank." }
        require(commands.isNotEmpty() && commands.size <= MAX_COMMANDS) {
            "A batch must contain 1..$MAX_COMMANDS strokes."
        }
        require(commands.map { it.commandId }.distinct().size == commands.size) {
            "Stroke command IDs must be unique within a batch."
        }
        require(commands.sumOf { it.points.size } <= MAX_TOTAL_POINTS) {
            "Stroke batch exceeds the $MAX_TOTAL_POINTS-sample safety limit."
        }
    }

    companion object {
        const val MAX_COMMANDS = 32
        const val MAX_TOTAL_POINTS = 32_768
    }
}

/**
 * Reports editor execution separately from measured pixel mutation. It does not claim that a
 * stroke depicts the intended anatomy, pose or finished artwork.
 */
data class NativeStudioStrokeReceipt(
    val commandId: String,
    val frameIndex: Int,
    val layerId: String,
    val commandAccepted: Boolean,
    val operationSettled: Boolean,
    val pixelWriteDelta: Long,
    val pixelChangeMeasured: Boolean,
    val pixelsChanged: Boolean,
)

data class NativeStudioStrokeBatchReceipt(
    val batchId: String,
    val receipts: List<NativeStudioStrokeReceipt>,
) {
    val completedCommandCount: Int get() = receipts.count { it.operationSettled }
    val changedCommandCount: Int get() = receipts.count { it.pixelsChanged }
}

/**
 * Sends planned strokes through the same StudioViewModel and DrawingManager as manual drawing.
 *
 * It never writes directly to FrameCacheManager. The editor therefore retains ownership of
 * frame/layer routing, linked-cel copy-on-write, compositing, history, undo/redo and save lifecycle.
 * Batches are sequential and non-atomic: completed strokes remain in the editor if a later stroke
 * fails or the caller cancels.
 */
class NativeStudioStrokeDispatcher(
    private val editor: StudioViewModel,
    private val operationTimeoutMillis: Long = DEFAULT_OPERATION_TIMEOUT_MILLIS,
) {
    private val mutex = Mutex()

    init {
        require(operationTimeoutMillis > 0) { "Operation timeout must be positive." }
    }

    suspend fun execute(batch: NativeStudioStrokeBatch): NativeStudioStrokeBatchReceipt =
        mutex.withLock {
            val initialState = editor.state.value
            require(initialState.scene.studioMode == StudioMode.RASTER_DRAWING) {
                "Native stroke automation requires Raster Drawing mode."
            }
            require(!initialState.animation.isPlaying) {
                "Pause playback before submitting an automated drawing batch."
            }

            val originalFrame = initialState.animation.currentFrame
            val originalLayerId = initialState.layersForFrame(originalFrame)
                .getOrNull(initialState.layers.activeLayerIndex)?.id
            val originalTool = initialState.tool.activeTool
            val originalBrush = initialState.tool.configs[DrawingTool.BRUSH] ?: ToolConfig()
            var primaryFailure: Throwable? = null

            try {
                val receipts = ArrayList<NativeStudioStrokeReceipt>(batch.commands.size)
                batch.commands.forEach { command ->
                    currentCoroutineContext().ensureActive()
                    receipts += executeOne(command)
                }
                NativeStudioStrokeBatchReceipt(batch.batchId, receipts)
            } catch (error: Throwable) {
                primaryFailure = error
                throw error
            } finally {
                withContext(NonCancellable) {
                    // Each recovery action is independent: a failed idle wait must not prevent
                    // restoring the user's brush or frame/layer selection.
                    runBestEffortCleanup(
                        primaryFailure = primaryFailure,
                        actions = listOf(
                            { awaitEditorIdle() },
                            { restoreBrush(originalTool, originalBrush) },
                            { restoreSelection(originalFrame, originalLayerId) },
                        ),
                    )
                    // Durability belongs to the editor's normal save lifecycle. Avoid
                    // serializing every frame after each small automation batch.
                }
            }
        }

    private suspend fun executeOne(command: NativeStudioStrokeCommand): NativeStudioStrokeReceipt {
        var state = editor.state.value
        require(state.scene.studioMode == StudioMode.RASTER_DRAWING) {
            "The editor left Raster Drawing mode while the batch was running."
        }
        require(!state.animation.isPlaying) {
            "Playback started while the drawing batch was running."
        }
        require(command.frameIndex in 0 until state.animation.totalFrames) {
            "Frame ${command.frameIndex} is outside the current project."
        }

        val stageWidth = state.project.stage.width
        val stageHeight = state.project.stage.height
        require(stageWidth > 0 && stageHeight > 0) { "Project stage dimensions are invalid." }
        require(command.points.all { it.x >= 0f && it.x < stageWidth && it.y >= 0f && it.y < stageHeight }) {
            "Stroke '${command.commandId}' contains samples outside the project stage."
        }

        val initialLayers = state.layersForFrame(command.frameIndex)
        val initialLayer = initialLayers.firstOrNull { it.id == command.layerId }
            ?: throw IllegalArgumentException(
                "Layer '${command.layerId}' does not exist on frame ${command.frameIndex}.",
            )
        validateTargetLayer(initialLayer)

        if (state.animation.currentFrame != command.frameIndex) {
            editor.handleIntent(StudioIntent.Playback.SetCurrentFrame(command.frameIndex))
            awaitEditorIdle()
        }

        state = editor.state.value
        val targetLayers = state.layersForFrame(command.frameIndex)
        val targetIndex = targetLayers.indexOfFirst { it.id == command.layerId }
        require(targetIndex >= 0) {
            "Layer '${command.layerId}' disappeared while selecting frame ${command.frameIndex}."
        }
        validateTargetLayer(targetLayers[targetIndex])

        if (state.layers.activeLayerIndex != targetIndex) {
            editor.handleIntent(StudioIntent.Layer.SelectLayer(targetIndex))
            awaitEditorIdle()
        }

        state = editor.state.value
        require(state.animation.currentFrame == command.frameIndex) {
            "The native editor did not select frame ${command.frameIndex}."
        }
        require(state.layersForFrame(command.frameIndex)
            .getOrNull(state.layers.activeLayerIndex)?.id == command.layerId
        ) {
            "The native editor did not select layer '${command.layerId}'."
        }

        // Configure the native brush via editor intents, then submit BakeStroke. The drawing
        // manager captures these settings in its own undoable stroke history.
        editor.handleIntent(StudioIntent.Draw.SelectTool(DrawingTool.BRUSH))
        editor.handleIntent(StudioIntent.Draw.SetBrushColor(command.color))
        editor.handleIntent(StudioIntent.Draw.SetBrushSize(command.sizePx))
        editor.handleIntent(StudioIntent.Draw.SetBrushOpacity(command.opacity))

        val beforeBitmap = editor.cacheManager.getFrame(command.layerId, command.frameIndex)
        val beforeDigest = bitmapDigest(beforeBitmap, stageWidth, stageHeight)
        val writesBefore = editor.cacheManager.pixelEdits

        editor.handleIntent(StudioIntent.Draw.BakeStroke(command.points))
        awaitEditorIdle()

        val afterBitmap = editor.cacheManager.getFrame(command.layerId, command.frameIndex)
        val afterDigest = bitmapDigest(afterBitmap, stageWidth, stageHeight)
        val writeDelta = (editor.cacheManager.pixelEdits - writesBefore).coerceAtLeast(0L)

        return NativeStudioStrokeReceipt(
            commandId = command.commandId,
            frameIndex = command.frameIndex,
            layerId = command.layerId,
            commandAccepted = true,
            operationSettled = true,
            pixelWriteDelta = writeDelta,
            pixelChangeMeasured = true,
            pixelsChanged = !beforeDigest.contentEquals(afterDigest),
        )
    }

    private fun validateTargetLayer(layer: com.donnclab.kinetiframe.core.document.Layer) {
        require(layer.type == LayerType.RASTER) {
            "Automated strokes can target raster layers only."
        }
        require(layer.isVisible) { "Target layer '${layer.id}' is hidden." }
        require(!layer.isLocked) { "Target layer '${layer.id}' is locked." }
    }

    private suspend fun awaitEditorIdle() {
        withTimeout(operationTimeoutMillis) { editor.hasUnsavedChanges() }
    }

    private fun restoreBrush(originalTool: DrawingTool, originalBrush: ToolConfig) {
        editor.handleIntent(StudioIntent.Draw.SelectTool(DrawingTool.BRUSH))
        editor.handleIntent(StudioIntent.Draw.SetBrushColor(originalBrush.color))
        editor.handleIntent(StudioIntent.Draw.SetBrushSize(originalBrush.size))
        editor.handleIntent(StudioIntent.Draw.SetBrushOpacity(originalBrush.opacity))
        editor.handleIntent(StudioIntent.Draw.SelectTool(originalTool))
    }

    private suspend fun restoreSelection(frameIndex: Int, layerId: String?) {
        if (editor.state.value.animation.currentFrame != frameIndex) {
            editor.handleIntent(StudioIntent.Playback.SetCurrentFrame(frameIndex))
            awaitEditorIdle()
        }
        if (layerId == null) return
        val state = editor.state.value
        val layers = state.layersForFrame(frameIndex)
        val layerIndex = layers.indexOfFirst { it.id == layerId }
        if (layerIndex >= 0 && state.layers.activeLayerIndex != layerIndex) {
            editor.handleIntent(StudioIntent.Layer.SelectLayer(layerIndex))
            awaitEditorIdle()
        }
    }

    /**
     * Hashes one row at a time so verification uses bounded memory even for large stages.
     * A missing frame is treated as a transparent bitmap.
     */
    private fun bitmapDigest(bitmap: Bitmap?, width: Int, height: Int): ByteArray {
        if (bitmap != null) {
            require(bitmap.width == width && bitmap.height == height) {
                "Native editor frame dimensions do not match the project stage."
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val pixels = IntArray(width)
        val rowBytes = ByteArray(width * 4)
        for (y in 0 until height) {
            if (bitmap == null) {
                pixels.fill(0)
            } else {
                bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
            }
            for (x in 0 until width) {
                val color = pixels[x]
                val offset = x * 4
                rowBytes[offset] = (color ushr 24).toByte()
                rowBytes[offset + 1] = (color ushr 16).toByte()
                rowBytes[offset + 2] = (color ushr 8).toByte()
                rowBytes[offset + 3] = color.toByte()
            }
            digest.update(rowBytes)
        }
        return digest.digest()
    }

    companion object {
        const val DEFAULT_OPERATION_TIMEOUT_MILLIS = 10_000L
    }
}


/**
 * Attempts every cleanup action in order, even when an earlier action fails.
 *
 * If the operation already failed, cleanup failures are attached to that original failure.
 * Otherwise the first cleanup failure is thrown and later failures are attached to it.
 */
internal suspend fun runBestEffortCleanup(
    primaryFailure: Throwable?,
    actions: List<suspend () -> Unit>,
) {
    var cleanupFailure: Throwable? = null
    actions.forEach { action ->
        try {
            action()
        } catch (failure: Throwable) {
            val firstFailure = cleanupFailure
            if (firstFailure == null) {
                cleanupFailure = failure
            } else if (firstFailure !== failure) {
                firstFailure.addSuppressed(failure)
            }
        }
    }

    val failure = cleanupFailure ?: return
    if (primaryFailure != null) {
        if (primaryFailure !== failure) primaryFailure.addSuppressed(failure)
    } else {
        throw failure
    }
}

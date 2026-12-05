package com.sarim.frameoverlay.brush

import android.graphics.Bitmap
import android.graphics.Rect
import com.donnclab.kinetiframe.studio.render.FrameCacheManager

/**
 * Compact dirty-rect pixel diff for a single raster cel edit.
 * Stores only the mutated rectangle (`beforePixels` & `afterPixels`) instead of full-frame bitmaps.
 */
data class RasterUndoEntry(
    val layerId: String,
    val frameIndex: Int,
    val bounds: Rect,
    val beforePixels: IntArray,
    val afterPixels: IntArray,
) {
    val estimatedBytes: Long
        get() = (beforePixels.size.toLong() + afterPixels.size.toLong()) * 4L
}

/**
 * Memory-bounded cross-layer and cross-frame undo/redo stack for raster cel edits.
 * Unlike KinetiFrame's per-session history (which clears on layer/frame switches), this stack
 * retains dirty-rect diffs across layer and frame changes while respecting CMF Phone 1's RAM budget.
 */
class RasterUndoHistory(
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
    private val undoStack = ArrayDeque<RasterUndoEntry>()
    private val redoStack = ArrayDeque<RasterUndoEntry>()
    private var retainedBytes = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size
    val totalRetainedBytes: Long get() = retainedBytes

    fun recordDiff(
        layerId: String,
        frameIndex: Int,
        bounds: Rect,
        beforeBitmap: Bitmap,
        afterBitmap: Bitmap,
    ) {
        if (bounds.isEmpty) return
        val w = bounds.width()
        val h = bounds.height()
        val before = IntArray(w * h)
        val after = IntArray(w * h)
        beforeBitmap.getPixels(before, 0, w, bounds.left, bounds.top, w, h)
        afterBitmap.getPixels(after, 0, w, bounds.left, bounds.top, w, h)
        if (before.contentEquals(after)) return

        clearRedo()
        val entry = RasterUndoEntry(layerId, frameIndex, Rect(bounds), before, after)
        undoStack.addLast(entry)
        retainedBytes += entry.estimatedBytes
        trimToBudget()
    }

    suspend fun undo(frameCache: FrameCacheManager): RasterUndoEntry? {
        val entry = undoStack.removeLastOrNull() ?: return null
        applyPixels(frameCache, entry, useBefore = true)
        redoStack.addLast(entry)
        return entry
    }

    suspend fun redo(frameCache: FrameCacheManager): RasterUndoEntry? {
        val entry = redoStack.removeLastOrNull() ?: return null
        applyPixels(frameCache, entry, useBefore = false)
        undoStack.addLast(entry)
        return entry
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        retainedBytes = 0L
    }

    private fun clearRedo() {
        while (redoStack.isNotEmpty()) {
            retainedBytes -= redoStack.removeLast().estimatedBytes
        }
    }

    private fun trimToBudget() {
        while (undoStack.size > maxEntries || (undoStack.size > 1 && retainedBytes > maxBytes)) {
            val evicted = undoStack.removeFirst()
            retainedBytes -= evicted.estimatedBytes
        }
    }

    private suspend fun applyPixels(frameCache: FrameCacheManager, entry: RasterUndoEntry, useBefore: Boolean) {
        val current = frameCache.getFrame(entry.layerId, entry.frameIndex)
            ?: error("Cannot apply undo/redo: cel bitmap missing for ${entry.layerId}@${entry.frameIndex}.")
        val mutable = current.copy(Bitmap.Config.ARGB_8888, true)
        val pixels = if (useBefore) entry.beforePixels else entry.afterPixels
        mutable.setPixels(
            pixels,
            0,
            entry.bounds.width(),
            entry.bounds.left,
            entry.bounds.top,
            entry.bounds.width(),
            entry.bounds.height(),
        )
        frameCache.putFrame(entry.layerId, entry.frameIndex, mutable)
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 24L * 1024 * 1024
        const val DEFAULT_MAX_ENTRIES = 64
    }
}

package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FlipaClipTool

/**
 * Remembers the last explicitly verified color independently for each FlipaClip tool.
 * Brush and Bucket have separate color controls and must never share one cache entry.
 */
internal class FlipaClipActiveColorCache {
    private val selectedByTool = mutableMapOf<FlipaClipTool, ColorRole>()

    fun isSelected(tool: FlipaClipTool, role: ColorRole): Boolean =
        selectedByTool[tool] == role

    fun recordSelected(tool: FlipaClipTool, role: ColorRole) {
        selectedByTool[tool] = role
    }

    fun clear() {
        selectedByTool.clear()
    }
}

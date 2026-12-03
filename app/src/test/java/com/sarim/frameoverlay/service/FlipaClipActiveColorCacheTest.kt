package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FlipaClipTool
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipActiveColorCacheTest {
    @Test
    fun brushAndBucketColorsAreTrackedIndependently() {
        val cache = FlipaClipActiveColorCache()
        cache.recordSelected(FlipaClipTool.BRUSH, ColorRole.CHARACTER)

        assertTrue(cache.isSelected(FlipaClipTool.BRUSH, ColorRole.CHARACTER))
        assertFalse(cache.isSelected(FlipaClipTool.BUCKET, ColorRole.CHARACTER))
    }

    @Test
    fun changingOneToolColorDoesNotChangeTheOtherToolColor() {
        val cache = FlipaClipActiveColorCache()
        cache.recordSelected(FlipaClipTool.BRUSH, ColorRole.OUTLINE)
        cache.recordSelected(FlipaClipTool.BUCKET, ColorRole.CHARACTER)
        cache.recordSelected(FlipaClipTool.BRUSH, ColorRole.ACCENT)

        assertTrue(cache.isSelected(FlipaClipTool.BRUSH, ColorRole.ACCENT))
        assertFalse(cache.isSelected(FlipaClipTool.BRUSH, ColorRole.OUTLINE))
        assertTrue(cache.isSelected(FlipaClipTool.BUCKET, ColorRole.CHARACTER))
    }

    @Test
    fun clearRemovesAllToolColorStateBetweenRuns() {
        val cache = FlipaClipActiveColorCache()
        cache.recordSelected(FlipaClipTool.BRUSH, ColorRole.CHARACTER)
        cache.recordSelected(FlipaClipTool.BUCKET, ColorRole.CHARACTER)

        cache.clear()

        assertFalse(cache.isSelected(FlipaClipTool.BRUSH, ColorRole.CHARACTER))
        assertFalse(cache.isSelected(FlipaClipTool.BUCKET, ColorRole.CHARACTER))
    }
}

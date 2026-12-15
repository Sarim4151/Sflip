package com.sarim.frameoverlay

import com.donnclab.kinetiframe.core.document.Layer
import com.donnclab.kinetiframe.core.document.LayerType
import org.junit.Assert.assertEquals
import org.junit.Test

class NativeEditorLayerSelectionTest {
    private val layers = listOf(
        Layer(name = "Paper", id = "paper", type = LayerType.BACKGROUND, zIndex = 0),
        Layer(name = "Background", id = "background", type = LayerType.RASTER, zIndex = 1),
        Layer(name = "Character", id = "character", type = LayerType.RASTER, zIndex = 2),
        Layer(name = "Locked Ink", id = "locked", type = LayerType.RASTER, isLocked = true, zIndex = 3),
        Layer(name = "Hidden Ink", id = "hidden", type = LayerType.RASTER, isVisible = false, zIndex = 4),
    )

    @Test
    fun defaultsToFirstVisibleUnlockedRasterInsteadOfPaper() {
        assertEquals(1, resolveInitialEditableLayerIndex(layers, preferredIndex = 0))
    }

    @Test
    fun preservesExistingVisibleUnlockedRasterSelection() {
        assertEquals(2, resolveInitialEditableLayerIndex(layers, preferredIndex = 2))
    }

    @Test
    fun replacesHiddenOrLockedRasterSelection() {
        assertEquals(1, resolveInitialEditableLayerIndex(layers, preferredIndex = 3))
        assertEquals(1, resolveInitialEditableLayerIndex(layers, preferredIndex = 4))
    }

    @Test
    fun fallsBackToFirstEditableLayerWhenNoRasterLayerExists() {
        val backgroundOnly = listOf(
            Layer(name = "Paper", id = "paper", type = LayerType.BACKGROUND),
            Layer(name = "Backdrop", id = "backdrop", type = LayerType.BACKGROUND),
        )
        assertEquals(0, resolveInitialEditableLayerIndex(backgroundOnly, preferredIndex = 99))
    }
}

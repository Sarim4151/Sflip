package com.sarim.frameoverlay.service

import com.sarim.frameoverlay.model.FlipaClipUiTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class FlipaClipVisualTargetResolverTest {
    private fun control(id: String, x: Int, y: Int) = FlipaClipVisualControlDetection(
        id = id, label = id, category = "TOOL",
        bounds = IntRect(x - 20, y - 20, x + 20, y + 20),
        confidence = 0.9f, selected = false
    )

    private fun profile(controls: List<FlipaClipVisualControlDetection> = listOf(
        control("brush", 200, 100),
        control("eraser", 300, 100),
        control("fill", 400, 100),
        control("lasso", 500, 100)
    )) = FlipaClipVisualUiProfile(
        toolbarDetected = true, editorMode = "Studio",
        canvasAspectRatio = 1.2f, canvasAspectLabel = "Wide canvas",
        canvasBounds = IntRect(40, 400, 1040, 1900),
        controls = controls
    )

    @Test fun mapsCanvasAndToolsAcrossDifferentScreenshotAndDisplaySizes() {
        val fallback = FlipaClipUiTargets.defaultForScreen(914f, 2032f)
        val result = FlipaClipVisualTargetResolver.resolve(
            profile(), 1080, 2400, 914, 2032, fallback
        )
        assertNotNull(result)
        assertEquals(33.85185f, result!!.canvasRect.left, 0.01f)
        assertEquals(338.5185f, result.brushTool.x, 0.01f)
        assertEquals(84.6667f, result.brushTool.y, 0.01f)
        assertEquals(338.5185f, result.bucketTool.x, 0.01f)
    }

    @Test fun rejectsMissingCanvasToolbarAndRequiredTools() {
        val fallback = FlipaClipUiTargets.defaultForScreen(914f, 2032f)
        assertNull(FlipaClipVisualTargetResolver.resolve(null,1080,2400,914,2032,fallback))
        assertNull(FlipaClipVisualTargetResolver.resolve(
            profile().copy(toolbarDetected=false),1080,2400,914,2032,fallback
        ))
        assertNull(FlipaClipVisualTargetResolver.resolve(
            profile().copy(canvasBounds=null),1080,2400,914,2032,fallback
        ))
        assertNull(FlipaClipVisualTargetResolver.resolve(
            profile(listOf(control("eraser",300,100),control("fill",400,100),control("lasso",500,100))),
            1080,2400,914,2032,fallback
        ))
    }

    @Test fun rejectsAmbiguousDuplicateToolDetections() {
        val fallback = FlipaClipUiTargets.defaultForScreen(914f, 2032f)
        val controls = profile().controls + control("brush", 250, 100)
        assertNull(FlipaClipVisualTargetResolver.resolve(
            profile(controls),1080,2400,914,2032,fallback
        ))
    }
}

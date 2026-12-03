package com.sarim.frameoverlay.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipaClipToolOptionsTest {
    @Test
    fun brushColoringIsDefaultAndBucketFillIsOptIn() {
        val config = FlipaClipDrawConfig()
        assertEquals(false, config.enableBucketFill)
        assertEquals(true, config.enableAutoColorSwitch)
    }

    @Test
    fun blankLabelsDoNotScheduleToolSettingsPanels() {
        assertTrue(buildFlipaClipToolOptions("", "   ").isEmpty())
    }

    @Test
    fun configuredLabelsAreTrimmedAndMappedToTheirParentTools() {
        assertEquals(
            mapOf(
                FlipaClipTool.BRUSH to "Size",
                FlipaClipTool.BUCKET to "Tolerance"
            ),
            buildFlipaClipToolOptions("  Size  ", "Tolerance ")
        )
    }

    @Test
    fun eitherToolCanBeConfiguredIndependently() {
        assertEquals(
            mapOf(FlipaClipTool.BRUSH to "Opacity"),
            buildFlipaClipToolOptions("Opacity", "")
        )
        assertEquals(
            mapOf(FlipaClipTool.BUCKET to "Contiguous"),
            buildFlipaClipToolOptions("", "Contiguous")
        )
    }
    @Test
    fun startingCelSelectionIsOptionalAndOneBased() {
        assertEquals(null, FlipaClipDrawConfig().startFromCel)
        assertEquals(3, FlipaClipDrawConfig(startFromCel = 3).startFromCel)
    }

    @Test
    fun eraserOptionIsOptionalAndUsesTheEraserParent() {
        assertEquals(
            mapOf(FlipaClipTool.ERASER to "Soft Eraser"),
            buildFlipaClipToolOptions("", "", " Soft Eraser ")
        )
        assertEquals(
            mapOf(
                FlipaClipTool.BRUSH to "Pencil",
                FlipaClipTool.BUCKET to "Contiguous",
                FlipaClipTool.ERASER to "Hard Eraser"
            ),
            buildFlipaClipToolOptions("Pencil", "Contiguous", "Hard Eraser")
        )
    }

    @Test
    fun brushPropertiesParseOnlyExplicitFiniteNumericValues() {
        assertEquals(
            mapOf("stabilizer" to 0.5f, "thickness" to 12f, "opacity" to 80f),
            buildFlipaClipBrushProperties(" 0.5 ", "12", "80")
        )
        assertEquals(
            mapOf("thickness" to 8f),
            buildFlipaClipBrushProperties("", "8", "not-a-number")
        )
        assertTrue(buildFlipaClipBrushProperties("NaN", "Infinity", "-Infinity").isEmpty())
    }

}

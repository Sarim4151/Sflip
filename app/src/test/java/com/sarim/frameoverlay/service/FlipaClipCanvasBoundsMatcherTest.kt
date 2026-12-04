package com.sarim.frameoverlay.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class FlipaClipCanvasBoundsMatcherTest {
    @Test fun mapsPortraitScreenshotBoundsToDifferentDisplayResolution() {
        val mapped = FlipaClipCanvasBoundsMatcher.toDisplayRect(
            IntRect(40, 500, 1040, 1900), 1080, 2400, 914, 2032
        )
        assertNotNull(mapped)
        assertEquals(33.85185f, mapped!!.left, 0.01f)
        assertEquals(423.3333f, mapped.top, 0.01f)
        assertEquals(880.1481f, mapped.right, 0.01f)
        assertEquals(1608.6666f, mapped.bottom, 0.01f)
    }

    @Test fun mapsLandscapeCanvasWithoutAssumingPortraitOrientation() {
        val mapped = FlipaClipCanvasBoundsMatcher.toDisplayRect(
            IntRect(300, 70, 2100, 1010), 2400, 1080, 2032, 914
        )
        assertNotNull(mapped)
        assertEquals(254f, mapped!!.left, 0.02f)
        assertEquals(59.24074f, mapped.top, 0.02f)
        assertEquals(1778f, mapped.right, 0.02f)
        assertEquals(854.7593f, mapped.bottom, 0.02f)
    }

    @Test fun rejectsEdgeConnectedBackgroundAndImplausibleRegions() {
        assertNull(FlipaClipCanvasBoundsMatcher.toDisplayRect(
            IntRect(0, 300, 1080, 1800), 1080, 2400, 1080, 2400
        ))
        assertNull(FlipaClipCanvasBoundsMatcher.toDisplayRect(
            IntRect(400, 800, 600, 900), 1080, 2400, 1080, 2400
        ))
        assertNull(FlipaClipCanvasBoundsMatcher.toDisplayRect(
            IntRect(30, 30, 1050, 2370), 1080, 2400, 1080, 2400
        ))
    }

    @Test fun rejectsInvalidAndMissingGeometry() {
        assertNull(FlipaClipCanvasBoundsMatcher.toDisplayRect(null, 1080, 2400, 1080, 2400))
        assertNull(FlipaClipCanvasBoundsMatcher.toDisplayRect(
            IntRect(20, 20, 10, 10), 1080, 2400, 1080, 2400
        ))
        assertNull(FlipaClipCanvasBoundsMatcher.toDisplayRect(
            IntRect(20, 20, 1000, 1000), 0, 2400, 1080, 2400
        ))
    }
}

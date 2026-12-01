package com.sarim.frameoverlay.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FlipaClipUiCatalogTest {
    @Test
    fun emptyWindowListProducesEmptyNonTruncatedSnapshot() {
        val snapshot = FlipaClipUiCatalog.scanRoots(emptyList())

        assertTrue(snapshot.controls.isEmpty())
        assertEquals(0, snapshot.visitedNodeCount)
        assertFalse(snapshot.truncated)
    }

    @Test
    fun scanRetainsVisibleRootEvenWhenItHasNoAccessibleLabel() {
        val root = AccessibilityNodeInfo.obtain()
        try {
            root.setPackageName("com.vblast.flipaclip")
            root.setClassName("android.view.ViewGroup")
            root.setVisibleToUser(true)
            root.setBoundsInScreen(Rect(0, 0, 1080, 2400))

            val snapshot = FlipaClipUiCatalog.scan(root)

            assertEquals(1, snapshot.visitedNodeCount)
            assertEquals(1, snapshot.controls.size)
            assertTrue(snapshot.controls.single().label.contains("android.view.ViewGroup"))
            assertEquals("com.vblast.flipaclip", snapshot.packageName)
        } finally {
            root.recycle()
        }
    }
}

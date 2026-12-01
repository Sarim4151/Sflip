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
    fun scanRetainsVisibleUnlabelledContainersAndInteractiveControls() {
        val root = AccessibilityNodeInfo.obtain()
        val child = AccessibilityNodeInfo.obtain()
        try {
            root.setPackageName("com.vblast.flipaclip")
            root.setClassName("android.view.ViewGroup")
            root.setVisibleToUser(true)
            root.setBoundsInScreen(Rect(0, 0, 1080, 2400))
            child.setPackageName("com.vblast.flipaclip")
            child.setClassName("android.widget.Button")
            child.setText("Undo")
            child.setClickable(true)
            child.setEnabled(true)
            child.setVisibleToUser(true)
            child.setBoundsInScreen(Rect(20, 20, 100, 100))
            root.addChild(child)

            val snapshot = FlipaClipUiCatalog.scan(root)

            assertEquals(2, snapshot.visitedNodeCount)
            assertEquals(2, snapshot.controls.size)
            assertTrue(snapshot.controls.any { it.label == "Undo" && it.clickable })
            assertTrue(snapshot.controls.any { it.label.contains("android.view.ViewGroup") })
        } finally {
            root.recycle()
            child.recycle()
        }
    }
}

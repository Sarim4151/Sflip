package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import com.sarim.frameoverlay.model.FlipaClipTransformAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FlipaClipTransformActionMatcherTest {
    private fun control(
        key: String,
        label: String,
        selected: Boolean = false,
        enabled: Boolean = true,
        clickable: Boolean = true
    ) = FlipaClipControlDescriptor(
        key = key, label = label, resourceId = null, className = "android.widget.Button",
        packageName = "com.vblast.flipaclip", hierarchyPath = "window[0]/$key",
        kind = FlipaClipControlKind.BUTTON, bounds = IntRect(10, 20, 90, 60),
        clickable = clickable, longClickable = false, checkable = true, checked = selected,
        scrollable = false, enabled = enabled, focusable = false, focused = false,
        selected = selected, editable = false, contextClickable = false, dismissable = false,
        password = false, multiline = false,
        actionIds = if (clickable) listOf(AccessibilityNodeInfo.ACTION_CLICK) else emptyList(),
        actionLabels = if (clickable) listOf("click") else emptyList()
    )

    private fun snapshot(
        vararg controls: FlipaClipControlDescriptor,
        capturedAt: Long = System.currentTimeMillis(),
        packageName: String = "com.vblast.flipaclip",
        truncated: Boolean = false
    ) = FlipaClipUiSnapshot(capturedAt, packageName, controls.toList(), controls.size, truncated)

    @Test fun resolvesExactActionsOnlyWhenTransformToolIsSelected() {
        val transform = control("transform", "Transform", selected = true)
        val horizontal = control("flip-h", "Flip Horizontal")
        val vertical = control("flip-v", "Flip Vertical")
        val delete = control("delete", "Delete Selection")
        val ui = snapshot(transform, horizontal, vertical, delete)
        assertEquals(horizontal, FlipaClipTransformActionMatcher.findAction(ui, FlipaClipTransformAction.FLIP_HORIZONTAL))
        assertEquals(vertical, FlipaClipTransformActionMatcher.findAction(ui, FlipaClipTransformAction.FLIP_VERTICAL))
        assertEquals(delete, FlipaClipTransformActionMatcher.findAction(ui, FlipaClipTransformAction.DELETE_SELECTION))
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(control("transform", "Transform")), FlipaClipTransformAction.FLIP_HORIZONTAL
        ))
    }

    @Test fun rejectsPartialAmbiguousDisabledAndNonClickableActions() {
        val transform = control("transform", "Transform", selected = true)
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(transform, control("partial", "Flip Horizontal Settings")),
            FlipaClipTransformAction.FLIP_HORIZONTAL
        ))
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(transform, control("a", "Flip Horizontal"), control("b", "Flip Horizontal")),
            FlipaClipTransformAction.FLIP_HORIZONTAL
        ))
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(transform, control("disabled", "Flip Horizontal", enabled = false)),
            FlipaClipTransformAction.FLIP_HORIZONTAL
        ))
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(transform, control("not-clickable", "Flip Horizontal", clickable = false)),
            FlipaClipTransformAction.FLIP_HORIZONTAL
        ))
    }

    @Test fun lassoSelectionNeedsSelectedTransformAndAllExactActions() {
        val now=System.currentTimeMillis(); val t=control("transform","Transform",selected=true)
        val active=snapshot(t,control("h","Flip Horizontal"),control("v","Flip Vertical"),control("d","Delete Selection"),capturedAt=now)
        assertEquals(true,FlipaClipLassoSelectionMatcher.hasActiveSelection(active,now))
        assertEquals(false,FlipaClipLassoSelectionMatcher.hasActiveSelection(snapshot(t,control("h","Flip Horizontal"),control("d","Delete Selection")),now))
        assertEquals(false,FlipaClipLassoSelectionMatcher.hasActiveSelection(snapshot(control("transform","Transform"),control("h","Flip Horizontal"),control("v","Flip Vertical"),control("d","Delete Selection")),now))
        assertEquals(false,FlipaClipLassoSelectionMatcher.hasActiveSelection(active.copy(capturedAtEpochMs=now-5000L),now))
    }


    @Test fun gestureReadinessDoesNotDependOnCustomDrawnSelectionMenuActions() {
        val now = System.currentTimeMillis()
        val transform = control("transform", "Transform", selected = true)
        assertEquals(true, FlipaClipTransformGestureGuard.isReady(snapshot(transform, capturedAt = now), now))
        assertEquals(false, FlipaClipTransformGestureGuard.isReady(
            snapshot(control("transform", "Transform", selected = false), capturedAt = now), now
        ))
        assertEquals(false, FlipaClipTransformGestureGuard.isReady(
            snapshot(transform, capturedAt = now - 5_000L), now
        ))
        assertEquals(false, FlipaClipTransformGestureGuard.isReady(
            snapshot(transform, capturedAt = now, truncated = true), now
        ))
    }

    @Test fun lassoPolygonValidationRejectsDegeneratePaths() {
        assertEquals(true,FlipaClipLassoPathValidator.isValidPolygon(listOf(FlipaClipStrokePoint(.1f,.1f),FlipaClipStrokePoint(.9f,.1f),FlipaClipStrokePoint(.9f,.9f))))
        assertEquals(true,FlipaClipLassoPathValidator.isValidPolygon(listOf(FlipaClipStrokePoint(.1f,.1f),FlipaClipStrokePoint(.9f,.1f),FlipaClipStrokePoint(.9f,.9f),FlipaClipStrokePoint(.1f,.1f))))
        assertEquals(false,FlipaClipLassoPathValidator.isValidPolygon(listOf(FlipaClipStrokePoint(.1f,.1f),FlipaClipStrokePoint(.5f,.5f),FlipaClipStrokePoint(.9f,.9f))))
        assertEquals(false,FlipaClipLassoPathValidator.isValidPolygon(listOf(FlipaClipStrokePoint(.1f,.1f),FlipaClipStrokePoint(.1f,.1f),FlipaClipStrokePoint(.1f,.1f))))
        assertEquals(false,FlipaClipLassoPathValidator.isValidPolygon(listOf(FlipaClipStrokePoint(Float.NaN,.1f),FlipaClipStrokePoint(.9f,.1f),FlipaClipStrokePoint(.9f,.9f))))
    }

    @Test fun rejectsStaleTruncatedAndForeignSnapshots() {
        val now = 10_000L
        val controls = arrayOf(
            control("transform", "Transform", selected = true),
            control("flip", "Flip Horizontal")
        )
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(*controls, capturedAt = now - 2_001L), FlipaClipTransformAction.FLIP_HORIZONTAL, now
        ))
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(*controls, capturedAt = now, truncated = true), FlipaClipTransformAction.FLIP_HORIZONTAL, now
        ))
        assertNull(FlipaClipTransformActionMatcher.findAction(
            snapshot(*controls, capturedAt = now, packageName = "other.package"), FlipaClipTransformAction.FLIP_HORIZONTAL, now
        ))
    }
}

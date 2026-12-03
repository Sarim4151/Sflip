package com.sarim.frameoverlay.service

import android.view.accessibility.AccessibilityNodeInfo
import com.sarim.frameoverlay.model.FlipaClipTool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FlipaClipFrameExecutionContractTest {
    @Test
    fun mapsProjectFrameToOneBasedFlipaClipNumberAndStableDrawingIdentity() {
        val stroke = FlipaClipFrameExecutionContractFactory.forStroke(4, 2, 3)
        val fill = FlipaClipFrameExecutionContractFactory.forFill(4, 2, 0)
        val backgroundStroke = FlipaClipFrameExecutionContractFactory.forStroke(4, 1, 0, "background")
        val foregroundStroke = FlipaClipFrameExecutionContractFactory.forStroke(4, 1, 0, "foreground")
        assertEquals(4, stroke.projectFrameIndex)
        assertEquals(5, stroke.expectedFrameNumber)
        assertEquals(2, stroke.expectedLayerIndex)
        assertEquals("frame-5-layer-2-layer-stroke-4", stroke.drawingId)
        assertEquals(FlipaClipFrameActionType.BUCKET_FILL, fill.actionType)
        assertFalse(stroke.drawingId == fill.drawingId)
        assertFalse(backgroundStroke.drawingId == foregroundStroke.drawingId)
    }

    @Test
    fun targetVerifierAcceptsOnlyTheExactFreshSelectedFrameAndLayer() {
        val now = System.currentTimeMillis()
        val contract = FlipaClipFrameExecutionContractFactory.forStroke(0, 1, 0)
        assertNull(FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot(now, 1, 1), now))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot(now, 2, 1), now))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot(now, 1, 2), now))
    }

    @Test
    fun targetVerifierRejectsStaleMissingAndAmbiguousEvidence() {
        val now = System.currentTimeMillis()
        val contract = FlipaClipFrameExecutionContractFactory.forStroke(0, 1, 0)
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot(now - 5_000L, 1, 1), now))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot(now, null, 1), now))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot(now, 1, null), now))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot(now, 1, 1, ambiguousSelectedFrame = true), now))
    }

    @Test
    fun targetVerifierRequiresTheCorrectLiveSelectedToolForEachCanvasAction() {
        val now = System.currentTimeMillis()
        val stroke = FlipaClipFrameExecutionContractFactory.forStroke(0, 1, 0)
        val fill = FlipaClipFrameExecutionContractFactory.forFill(0, 1, 0)

        assertNull(FlipaClipFrameExecutionTargetVerifier.failureReason(
            stroke, snapshot(now, 1, 1, selectedTool = "Brush"), now
        ))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(
            stroke, snapshot(now, 1, 1, selectedTool = "Eraser"), now
        ))
        assertNull(FlipaClipFrameExecutionTargetVerifier.failureReason(
            fill, snapshot(now, 1, 1, selectedTool = "Bucket"), now
        ))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(
            fill, snapshot(now, 1, 1, selectedTool = "Brush"), now
        ))
        assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(
            stroke, snapshot(now, 1, 1, selectedTool = null), now
        ))
    }

    @Test
    fun strokeContractsRequireTheMatchingSelectedDrawingTool() {
        val now = System.currentTimeMillis()
        val cases = listOf(
            Triple(FlipaClipTool.BRUSH, FlipaClipFrameActionType.STROKE, "Brush"),
            Triple(FlipaClipTool.ERASER, FlipaClipFrameActionType.ERASER_STROKE, "Eraser"),
            Triple(FlipaClipTool.SMUDGE, FlipaClipFrameActionType.SMUDGE_STROKE, "Smudge"),
            Triple(FlipaClipTool.BLUR, FlipaClipFrameActionType.BLUR_STROKE, "Blur"),
            Triple(FlipaClipTool.LASSO, FlipaClipFrameActionType.LASSO_SELECTION, "Lasso")
        )
        cases.forEachIndexed { index, (tool, actionType, label) ->
            val contract = FlipaClipFrameExecutionContractFactory.forStroke(
                0, 1, index, tool = tool
            )
            assertEquals(actionType, contract.actionType)
            assertNull(FlipaClipFrameExecutionTargetVerifier.failureReason(
                contract, snapshot(now, 1, 1, selectedTool = label), now
            ))
            if (tool != FlipaClipTool.BRUSH) {
                assertNotNull(FlipaClipFrameExecutionTargetVerifier.failureReason(
                    contract, snapshot(now, 1, 1, selectedTool = "Brush"), now
                ))
            }
        }
    }

    @Test
    fun dispatchAcceptanceIsDistinctFromGestureCompletionAndVisualVerification() {
        val contract = FlipaClipFrameExecutionContractFactory.forStroke(2, 1, 0)
        val accepted = FlipaClipFrameExecutionResult(
            contract,
            FlipaClipFrameActionOutcome.DISPATCH_ACCEPTED,
            FlipaClipPostDrawVisualVerificationState.NOT_RUN,
            "Android accepted the gesture; completion callback is pending."
        )
        assertEquals(FlipaClipFrameActionOutcome.DISPATCH_ACCEPTED, accepted.actionOutcome)
        assertEquals(FlipaClipPostDrawVisualVerificationState.NOT_RUN, accepted.postDrawVisualVerificationState)
    }

    @Test
    fun gestureCompletionDoesNotClaimVisualVerification() {
        val contract = FlipaClipFrameExecutionContractFactory.forStroke(2, 1, 0)
        val result = FlipaClipFrameExecutionResult(
            contract,
            FlipaClipFrameActionOutcome.GESTURE_COMPLETED,
            FlipaClipPostDrawVisualVerificationState.NOT_IMPLEMENTED,
            "Gesture callback completed; rendered pixels were not compared."
        )
        assertEquals(FlipaClipFrameActionOutcome.GESTURE_COMPLETED, result.actionOutcome)
        assertEquals(FlipaClipPostDrawVisualVerificationState.NOT_IMPLEMENTED, result.postDrawVisualVerificationState)
    }

    private fun snapshot(
        capturedAt: Long,
        selectedFrame: Int?,
        selectedLayer: Int?,
        ambiguousSelectedFrame: Boolean = false,
        selectedTool: String? = "Brush"
    ): FlipaClipUiSnapshot {
        val controls = mutableListOf<FlipaClipControlDescriptor>()
        selectedTool?.let { label ->
            controls += FlipaClipControlDescriptor(
                key = "tool-" + label.lowercase(),
                label = label,
                resourceId = null,
                className = "android.widget.Button",
                packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
                hierarchyPath = "window[0]/tool-" + label.lowercase(),
                kind = FlipaClipControlKind.TOOL,
                bounds = IntRect(0, 0, 80, 40),
                clickable = true,
                longClickable = false,
                checkable = true,
                checked = true,
                scrollable = false,
                enabled = true,
                focusable = false,
                focused = false,
                selected = true,
                editable = false,
                contextClickable = false,
                dismissable = false,
                password = false,
                multiline = false,
                actionIds = listOf(AccessibilityNodeInfo.ACTION_CLICK),
                actionLabels = listOf("click")
            )
        }
        if (selectedFrame != null) {
            controls += control("Frame " + selectedFrame, FlipaClipControlKind.FRAME_NAVIGATION, true, "frame-" + selectedFrame)
            if (ambiguousSelectedFrame) {
                controls += control("Frame " + (selectedFrame + 1), FlipaClipControlKind.FRAME_NAVIGATION, true, "frame-ambiguous")
            }
        }
        if (selectedLayer != null) {
            controls += control("Layer " + selectedLayer, FlipaClipControlKind.UNKNOWN, true, "layer-" + selectedLayer)
        }
        val otherLayer = if (selectedLayer == 1) 2 else 1
        controls += control("Layer " + otherLayer, FlipaClipControlKind.UNKNOWN, false, "layer-" + otherLayer)
        return FlipaClipUiSnapshot(
            capturedAtEpochMs = capturedAt,
            packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
            controls = controls,
            visitedNodeCount = controls.size,
            truncated = false
        )
    }

    private fun control(label: String, kind: FlipaClipControlKind, selected: Boolean, key: String) =
        FlipaClipControlDescriptor(
            key = key,
            label = label,
            resourceId = null,
            className = "android.widget.Button",
            packageName = FlipaClipUiSnapshotGuard.FLIPACLIP_PACKAGE,
            hierarchyPath = "window[0]/" + key,
            kind = kind,
            bounds = IntRect(0, 0, 80, 40),
            clickable = true,
            longClickable = false,
            checkable = true,
            checked = selected,
            scrollable = false,
            enabled = true,
            focusable = false,
            focused = false,
            selected = selected,
            editable = false,
            contextClickable = false,
            dismissable = false,
            password = false,
            multiline = false,
            actionIds = emptyList(),
            actionLabels = emptyList()
        )
    @Test
    fun drawingToolGuardRequiresCachedIntentAndMatchingLiveSelection() {
        val now = System.currentTimeMillis()
        val brush = FlipaClipTool.BRUSH
        val bucket = FlipaClipTool.BUCKET
        val brushSnapshot = snapshot(now, 1, 1, selectedTool = "Brush")
        val bucketSnapshot = snapshot(now, 1, 1, selectedTool = "Bucket")

        assertNull(FlipaClipDrawingToolGuard.failureReason(
            brush, brush, "Studio", brushSnapshot, now
        ))
        assertNotNull(FlipaClipDrawingToolGuard.failureReason(
            brush, bucket, "Studio", brushSnapshot, now
        ))
        assertNotNull(FlipaClipDrawingToolGuard.failureReason(
            brush, brush, "Classic", brushSnapshot, now
        ))
        assertNotNull(FlipaClipDrawingToolGuard.failureReason(
            brush, brush, "Studio", snapshot(now, 1, 1, selectedTool = "Eraser"), now
        ))
        assertNull(FlipaClipDrawingToolGuard.failureReason(
            bucket, bucket, "Studio", bucketSnapshot, now
        ))
        assertNotNull(FlipaClipDrawingToolGuard.failureReason(
            bucket, brush, "Studio", bucketSnapshot, now
        ))
    }

    @Test
    fun drawingToolGuardSupportsEraserSmudgeAndBlur() {
        val now = System.currentTimeMillis()
        val supported = listOf(
            FlipaClipTool.ERASER to "Eraser",
            FlipaClipTool.SMUDGE to "Smudge",
            FlipaClipTool.BLUR to "Blur",
            FlipaClipTool.LASSO to "Lasso"
        )
        supported.forEach { (tool, label) ->
            assertNull(FlipaClipDrawingToolGuard.failureReason(
                tool, tool, "Studio", snapshot(now, 1, 1, selectedTool = label), now
            ))
        }
        assertNotNull(FlipaClipDrawingToolGuard.failureReason(
            FlipaClipTool.LASSO, FlipaClipTool.LASSO, "Studio",
            snapshot(now, 1, 1, selectedTool = "Brush"), now
        ))
    }

    @Test
    fun drawingToolGuardRejectsStaleAndAmbiguousLiveSnapshots() {
        val now = System.currentTimeMillis()
        val brush = FlipaClipTool.BRUSH
        assertNotNull(FlipaClipDrawingToolGuard.failureReason(
            brush, brush, "Studio", snapshot(now - 5_000L, 1, 1), now
        ))
        assertNotNull(FlipaClipDrawingToolGuard.failureReason(
            brush, brush, "Studio",
            snapshot(now, 1, 1).copy(truncated = true), now
        ))
    }

}

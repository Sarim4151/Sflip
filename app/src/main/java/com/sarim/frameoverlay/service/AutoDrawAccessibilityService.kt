package com.sarim.frameoverlay.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.WindowManager
import android.util.DisplayMetrics
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.ViewConfiguration
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.BackgroundMode
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.FlipaClipDrawConfig
import com.sarim.frameoverlay.model.FlipaClipTool
import com.sarim.frameoverlay.model.FlipaClipTransformAction
import com.sarim.frameoverlay.model.FlipaClipUiTargets
import com.sarim.frameoverlay.model.NormalizedStroke

class AutoDrawAccessibilityService : AccessibilityService() {

    companion object {
        private const val FLIPACLIP_PACKAGE = "com.vblast.flipaclip"
        private const val SCREENSHOT_MIN_INTERVAL_MS = 1_000L
        private const val MAX_SCREENSHOT_DIMENSION = 640
        @Volatile
        var instance: AutoDrawAccessibilityService? = null
            private set

        @Volatile
        var latestUiSnapshot: FlipaClipUiSnapshot? = null
            private set

        /** Short-lived, downscaled diagnostic capture; never written to disk. */
        @Volatile
        var latestFlipaClipScreenshot: Bitmap? = null
            private set

        @Volatile
        var latestScreenshotCapturedAtEpochMs: Long? = null
            private set

        @Volatile
        var latestVisualTextDetections: List<FlipaClipVisualTextDetection> = emptyList()
            private set

        @Volatile
        var latestVisualUiProfile: FlipaClipVisualUiProfile? = null
            private set

        @Volatile
        var latestFrameExecutionResults: List<FlipaClipFrameExecutionResult> = emptyList()
            private set

        @Volatile
        var latestExecutionFailureReason: String? = null
            private set
    }

    private sealed interface DrawStep {
        data class SelectTool(val tool: FlipaClipTool) : DrawStep
        data class SelectToolOption(val parentTool: FlipaClipTool, val optionLabel: String) : DrawStep
        data class SetBrushProperty(val property: FlipaClipBrushPropertyMatcher.Property, val value: Float) : DrawStep
        data class SetBucketThreshold(val percent: Float) : DrawStep
        data class ApplyTransformAction(val action: FlipaClipTransformAction) : DrawStep
        data class SwitchEditorMode(val destination: String) : DrawStep
        data class EnsureLayerCount(val requiredCount: Int) : DrawStep
        data class SwitchLayer(val layerIndex: Int) : DrawStep
        data class SelectFrame(val frameNumber: Int) : DrawStep
        data class SelectCel(val celNumber: Int) : DrawStep
        data class SelectColor(val tool: FlipaClipTool, val role: ColorRole) : DrawStep
        data class DrawStroke(val contract: FlipaClipFrameExecutionContract, val stroke: NormalizedStroke) : DrawStep
        data class BucketFill(val contract: FlipaClipFrameExecutionContract, val fill: FillTarget) : DrawStep
        data class ClickRole(val role: FlipaClipControlRole, val delayAfterMs: Long, val requireTimelineChange: Boolean) : DrawStep
        data class ReportProgress(val frameIndex: Int, val totalFrames: Int, val sceneTitle: String, val phase: String) : DrawStep
    }

    private val handler = Handler(Looper.getMainLooper())
    private val catalogRefresh = Runnable { refreshUiCatalog() }
    private val visualCapture = Runnable { captureFlipaClipDisplay() }
    private var lastScreenshotRequestAtMs = 0L
    private var textRecognizer: com.google.mlkit.vision.text.TextRecognizer? = null
    @Volatile private var isCancelled = false
    private var isDrawingActive = false
    private val pauseGate = DrawingPauseGate()
    private val completionGate = DrawingCompletionGate()
    private var activeTool: FlipaClipTool? = null
    private val activeColors = FlipaClipActiveColorCache()
    private var activeLayer: Int? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        refreshUiCatalog()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // An accessibility service can be disabled while a gesture or queued step is active.
        // Cancel first so no saved continuation can dispatch more input after unbinding.
        cancelDrawing()
        handler.removeCallbacks(catalogRefresh)
        handler.removeCallbacks(visualCapture)
        instance = null
        latestUiSnapshot = null
        latestFlipaClipScreenshot?.recycle()
        latestFlipaClipScreenshot = null
        latestScreenshotCapturedAtEpochMs = null
        latestVisualTextDetections = emptyList()
        latestVisualUiProfile = null
        latestFrameExecutionResults = emptyList()
        latestExecutionFailureReason = null
        textRecognizer?.close()
        textRecognizer = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // FlipaClip can emit several hierarchy events for one gesture. Debounce them
        // so the complete window tree is rescanned after the UI settles.
        handler.removeCallbacks(catalogRefresh)
        handler.postDelayed(catalogRefresh, 90L)
        // FlipaClip renders many toolbar/timeline controls directly into its canvas.
        // Capture only its own foreground accessibility events, at a strict rate limit.
        if (event.packageName?.toString() == FLIPACLIP_PACKAGE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            handler.removeCallbacks(visualCapture)
            handler.postDelayed(visualCapture, 320L)
        }
    }

    /** Captures the current live hierarchy; this never clicks or changes a control. */
    /**
     * Acquires fresh FlipaClip window roots. The caller must pass them to a
     * consuming scanner/action path, which recycles every returned node.
     */
    private fun acquireFlipaClipRoots() = buildList {
        val activeRoot = rootInActiveWindow
        if (activeRoot != null && activeRoot.packageName?.toString() == FLIPACLIP_PACKAGE) {
            add(activeRoot)
            return@buildList
        }
        activeRoot?.recycle()
        windows.mapNotNull { it.root }.forEach { root ->
            if (root.packageName?.toString() == FLIPACLIP_PACKAGE) add(root)
            else root.recycle()
        }
    }

    fun refreshUiCatalog(): FlipaClipUiSnapshot =
        FlipaClipUiCatalog.scanRoots(acquireFlipaClipRoots()).also { latestUiSnapshot = it }


    /**
     * Identifies the current FlipaClip canvas from a fresh screenshot. No saved screen
     * coordinates or user-dragged calibration points participate in this decision.
     */
    fun detectCanvasBounds(onResult: (RectF?) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isDrawingActive) return false
        val before = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) || before.truncated) return false
        captureStrokeVerificationImage { image ->
            if (image == null || image.isRecycled) {
                image?.let { if (!it.isRecycled) it.recycle() }
                onResult(null)
                return@captureStrokeVerificationImage
            }

            // The screenshot used to identify the canvas must also become the live
            // visual profile consumed by drawFrames. Previously this capture was
            // recycled here while drawFrames depended on a separate, event-triggered
            // screenshot that might not exist (or might already be stale). That made
            // the entire drawing run fail before its first stroke.
            var retainedForDrawing = false
            try {
                val after = refreshUiCatalog()
                if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(after) || after.truncated) {
                    onResult(null)
                    return@captureStrokeVerificationImage
                }
                val profile = FlipaClipReferenceIconRecognizer.recognize(image)
                val metrics = DisplayMetrics()
                @Suppress("DEPRECATION")
                (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
                val mapped = FlipaClipCanvasBoundsMatcher.toDisplayRect(
                    profile.canvasBounds, image.width, image.height,
                    metrics.widthPixels, metrics.heightPixels
                )
                if (mapped == null || !profile.toolbarDetected) {
                    onResult(null)
                    return@captureStrokeVerificationImage
                }

                val previous = latestFlipaClipScreenshot
                latestFlipaClipScreenshot = image
                latestScreenshotCapturedAtEpochMs = System.currentTimeMillis()
                latestVisualUiProfile = profile
                latestVisualTextDetections = emptyList()
                retainedForDrawing = true
                if (previous != null && previous !== image && !previous.isRecycled) previous.recycle()

                val canvasRect = RectF(mapped.left, mapped.top, mapped.right, mapped.bottom)
                // Wait for OCR on this exact capture before allowing drawFrames to
                // evaluate the Studio/Classic selector. Do not use an older screenshot's
                // text detections to authorize the new capture.
                analyzeScreenshotText(image) { onResult(canvasRect) }
            } catch (_: RuntimeException) {
                onResult(null)
            } finally {
                if (!retainedForDrawing && !image.isRecycled) image.recycle()
            }
        }
        return true
    }

    private fun detectCanvasRectFromScreenshot(bitmap: Bitmap): RectF? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val profile = FlipaClipReferenceIconRecognizer.recognize(bitmap)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
        val mapped = FlipaClipCanvasBoundsMatcher.toDisplayRect(
            profile.canvasBounds, bitmap.width, bitmap.height,
            metrics.widthPixels, metrics.heightPixels
        ) ?: return null
        return RectF(mapped.left, mapped.top, mapped.right, mapped.bottom)
    }

    private fun normalizedCanvasBoundsFromScreenshot(bitmap: Bitmap): FlipaClipNormalizedCanvasBounds? {
        val displayRect = detectCanvasRectFromScreenshot(bitmap) ?: return null
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
        if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) return null
        return runCatching {
            FlipaClipNormalizedCanvasBounds(
                displayRect.left / metrics.widthPixels,
                displayRect.top / metrics.heightPixels,
                displayRect.right / metrics.widthPixels,
                displayRect.bottom / metrics.heightPixels
            )
        }.getOrNull()
    }


    /**
     * Captures a temporary, downscaled screenshot after FlipaClip emits a UI event.
     * This is a visual-inspection fallback only: it does not click, OCR, upload, or save
     * the screen. The hardware buffer and intermediate bitmaps are released immediately.
     */
    private fun captureFlipaClipDisplay() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val now = System.currentTimeMillis()
        if (now - lastScreenshotRequestAtMs < SCREENSHOT_MIN_INTERVAL_MS) return
        lastScreenshotRequestAtMs = now
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val buffer = screenshot.hardwareBuffer
                    var wrapped: Bitmap? = null
                    try {
                        wrapped = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                        val source = wrapped ?: return
                        val scale = minOf(1f, MAX_SCREENSHOT_DIMENSION.toFloat() /
                            maxOf(source.width, source.height).coerceAtLeast(1))
                        val scaled = if (scale < 1f) {
                            Bitmap.createScaledBitmap(source,
                                (source.width * scale).toInt().coerceAtLeast(1),
                                (source.height * scale).toInt().coerceAtLeast(1), true)
                        } else source
                        val diagnosticCopy = scaled.copy(Bitmap.Config.ARGB_8888, false)
                        if (scaled !== source) scaled.recycle()
                        source.recycle()
                        val previous = latestFlipaClipScreenshot
                        latestFlipaClipScreenshot = diagnosticCopy
                        latestScreenshotCapturedAtEpochMs = System.currentTimeMillis()
                        latestVisualUiProfile = FlipaClipReferenceIconRecognizer.recognize(diagnosticCopy)
                        analyzeScreenshotText(diagnosticCopy)
                        if (previous != null && previous !== diagnosticCopy && !previous.isRecycled) previous.recycle()
                    } catch (_: RuntimeException) {
                        // Screenshot capture is best-effort; secure/unsupported surfaces
                        // must never interrupt the normal accessibility inventory.
                    } finally {
                        wrapped?.let { if (!it.isRecycled) it.recycle() }
                        buffer.close()
                    }
                }

                override fun onFailure(errorCode: Int) {
                    // Retain the last successful diagnostic image and keep scanning nodes.
                }
            })
        } catch (_: RuntimeException) {
            // API/device restrictions are expected on some displays.
        }
    }

    /**
     * Takes an isolated, downscaled FlipaClip screenshot for before/after canvas comparison.
     * It never saves or uploads the image and never uses visual recognition to authorize taps.
     */
    private fun captureStrokeVerificationImage(onCaptured: (Bitmap?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onCaptured(null)
            return
        }
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    val buffer = screenshot.hardwareBuffer
                    var wrapped: Bitmap? = null
                    var result: Bitmap? = null
                    try {
                        wrapped = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                        val source = wrapped
                        if (source != null) {
                            val scale = minOf(1f, MAX_SCREENSHOT_DIMENSION.toFloat() /
                                maxOf(source.width, source.height).coerceAtLeast(1))
                            val scaled = if (scale < 1f) {
                                Bitmap.createScaledBitmap(
                                    source,
                                    (source.width * scale).toInt().coerceAtLeast(1),
                                    (source.height * scale).toInt().coerceAtLeast(1),
                                    true
                                )
                            } else source
                            result = scaled.copy(Bitmap.Config.ARGB_8888, false)
                            if (scaled !== source) scaled.recycle()
                        }
                    } catch (_: RuntimeException) {
                        result?.recycle()
                        result = null
                    } finally {
                        wrapped?.let { if (!it.isRecycled) it.recycle() }
                        buffer.close()
                    }
                    onCaptured(result)
                }

                override fun onFailure(errorCode: Int) {
                    onCaptured(null)
                }
            })
        } catch (_: RuntimeException) {
            onCaptured(null)
        }
    }

    private fun verifyVisibleCanvasChange(
        before: Bitmap?,
        after: Bitmap?,
        canvasRect: RectF
    ): FlipaClipPostDrawVisualVerificationState {
        if (before == null || after == null || before.isRecycled || after.isRecycled ||
            before.width != after.width || before.height != after.height
        ) return FlipaClipPostDrawVisualVerificationState.UNAVAILABLE
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
        if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) {
            return FlipaClipPostDrawVisualVerificationState.UNAVAILABLE
        }
        val normalized = FlipaClipNormalizedCanvasBounds(
            left = canvasRect.left / metrics.widthPixels,
            top = canvasRect.top / metrics.heightPixels,
            right = canvasRect.right / metrics.widthPixels,
            bottom = canvasRect.bottom / metrics.heightPixels
        )
        val beforePixels = IntArray(before.width * before.height)
        val afterPixels = IntArray(after.width * after.height)
        before.getPixels(beforePixels, 0, before.width, 0, 0, before.width, before.height)
        after.getPixels(afterPixels, 0, after.width, 0, 0, after.width, after.height)
        val changed = FlipaClipCanvasChangeVerifier.hasVisibleChange(
            beforePixels, afterPixels, before.width, before.height, normalized
        )
        return if (changed) FlipaClipPostDrawVisualVerificationState.VERIFIED
        else FlipaClipPostDrawVisualVerificationState.UNAVAILABLE
    }

    /**
     * Runs bundled, on-device OCR on a private bitmap copy. Results remain read-only:
     * OCR text is shown with screenshot-pixel bounds and a heuristic quality score,
     * never converted into taps or automatic control actions.
     */
    private fun analyzeScreenshotText(bitmap: Bitmap, onComplete: (() -> Unit)? = null) {
        val analysisBitmap = try {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } catch (_: RuntimeException) {
            return
        } ?: return
        val recognizer = textRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .also { textRecognizer = it }
        try {
            recognizer.process(InputImage.fromBitmap(analysisBitmap, 0))
                .addOnSuccessListener(mainExecutor) { result ->
                    val detections = result.textBlocks.flatMap { block ->
                        block.lines.mapNotNull { line ->
                            val text = line.text.trim().take(100)
                            val box = line.boundingBox ?: return@mapNotNull null
                            if (text.isBlank() || box.width() <= 0 || box.height() <= 0) return@mapNotNull null
                            val bounds = IntRect(box.left, box.top, box.right, box.bottom)
                            val match = FlipaClipVisualTextHeuristics.matchAccessibilityLabel(
                                text,
                                latestUiSnapshot?.controls.orEmpty()
                            )
                            FlipaClipVisualTextDetection(
                                text = text,
                                bounds = bounds,
                                category = FlipaClipVisualTextHeuristics.category(text),
                                qualityScore = FlipaClipVisualTextHeuristics.qualityScore(text, bounds),
                                accessibilityMatchLabel = match?.first,
                                accessibilityMatchScore = match?.second
                            )
                        }
                    }.sortedWith(compareBy<FlipaClipVisualTextDetection> { it.bounds.top }.thenBy { it.bounds.left })
                    latestVisualTextDetections = detections
                    val screenshot = latestFlipaClipScreenshot
                    val displayMetrics = DisplayMetrics()
                    @Suppress("DEPRECATION")
                    (getSystemService(WINDOW_SERVICE) as? WindowManager)
                        ?.defaultDisplay
                        ?.getRealMetrics(displayMetrics)
                    val mode = FlipaClipEditorModeDetector.detect(
                        snapshot = latestUiSnapshot,
                        textDetections = detections,
                        accessibilityScreenWidth = displayMetrics.widthPixels,
                        accessibilityScreenHeight = displayMetrics.heightPixels,
                        visualScreenWidth = screenshot?.width ?: 0,
                        visualScreenHeight = screenshot?.height ?: 0
                    )
                    latestVisualUiProfile = latestVisualUiProfile?.copy(editorMode = mode)
                    onComplete?.invoke()
                }
                .addOnFailureListener(mainExecutor) {
                    // Keep drawing blocked if this capture cannot establish the editor mode.
                    latestVisualTextDetections = emptyList()
                    onComplete?.invoke()
                }
                .addOnCompleteListener {
                    if (!analysisBitmap.isRecycled) analysisBitmap.recycle()
                }
        } catch (_: RuntimeException) {
            if (!analysisBitmap.isRecycled) analysisBitmap.recycle()
            latestVisualTextDetections = emptyList()
            onComplete?.invoke()
        }
    }

    /** Re-resolves a discovered control immediately before performing its advertised action. */
    fun performDetectedAction(controlKey: String, actionId: Int): Boolean {
        val snapshot = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) return false
        val descriptor = snapshot.controls.filter { it.key == controlKey }.singleOrNull() ?: return false
        if (!descriptor.enabled || actionId !in descriptor.actionIds) return false
        return performLiveAccessibilityAction(descriptor, actionId)
    }


    /**
     * Selects a contiguous timeline frame range using FlipaClip's documented
     * long-press-and-swipe interaction. Coordinates come only from a fresh,
     * unique frame inventory; success requires a verified post-gesture selection.
     */
    fun selectFrameRange(
        startFrame: Int,
        endFrame: Int,
        onResult: (Boolean) -> Unit
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isDrawingActive) return false
        val before = refreshUiCatalog()
        // Studio's expanded timeline supports range selection; never send this gesture
        // in Classic or an ambiguous editor layout, even if frame-like nodes are present.
        if (detectEditorMode(before) != "Studio") return false
        val plan = FlipaClipFrameRangeGesturePlanner.create(before, startFrame, endFrame) ?: return false
        val holdPath = Path().apply { moveTo(plan.anchorX.toFloat(), plan.anchorY.toFloat()) }
        val holdDuration = ViewConfiguration.getLongPressTimeout().toLong().coerceAtLeast(1L)
        val hold = try {
            GestureDescription.StrokeDescription(holdPath, 0L, holdDuration, true)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val dragPath = Path().apply {
            moveTo(plan.anchorX.toFloat(), plan.anchorY.toFloat())
            lineTo(plan.targetX.toFloat(), plan.targetY.toFloat())
        }
        val continuation = try {
            hold.continueStroke(dragPath, 0L, 300L, false)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val holdGesture = GestureDescription.Builder().addStroke(hold).build()
        val dragGesture = GestureDescription.Builder().addStroke(continuation).build()
        val accepted = try {
            dispatchGesture(holdGesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (isDrawingActive) {
                        onResult(false)
                        return
                    }
                    val dragAccepted = try {
                        dispatchGesture(dragGesture, object : GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription?) {
                                handler.postDelayed({
                                    val after = refreshUiCatalog()
                                    onResult(FlipaClipTimelineStateMatcher.rangeSelectionTransition(
                                        before, after, startFrame, endFrame
                                    ))
                                }, 180L)
                            }

                            override fun onCancelled(gestureDescription: GestureDescription?) {
                                onResult(false)
                            }
                        }, null)
                    } catch (_: RuntimeException) {
                        false
                    }
                    if (!dragAccepted) onResult(false)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onResult(false)
                }
            }, null)
        } catch (_: RuntimeException) {
            false
        }
        return accepted
    }

    /**
     * Extends the selected cel by dragging its right edge to an explicitly visible
     * frame ruler position. All gesture coordinates come from the current Studio
     * accessibility tree; the postcondition checks the cel bounds and unchanged
     * frame/cel inventories before reporting success.
     */
    fun extendSelectedCelExposureToFrame(
        targetFrameNumber: Int,
        onResult: (Boolean) -> Unit
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isDrawingActive || targetFrameNumber <= 0) {
            return false
        }
        val before = refreshUiCatalog()
        if (detectEditorMode(before) != "Studio") return false
        val selectedCel = FlipaClipTimelineStateMatcher.selectedCelIndex(before) ?: return false
        val plan = FlipaClipExposureStretchGesturePlanner.create(
            before, selectedCel, targetFrameNumber
        ) ?: return false
        val path = Path().apply {
            moveTo(plan.anchorX.toFloat(), plan.anchorY.toFloat())
            lineTo(plan.targetX.toFloat(), plan.targetY.toFloat())
        }
        val stroke = try {
            GestureDescription.StrokeDescription(path, 0L, 450L)
        } catch (_: IllegalArgumentException) {
            return false
        }
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return try {
            dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    handler.postDelayed({
                        val after = refreshUiCatalog()
                        onResult(
                            detectEditorMode(after) == "Studio" &&
                                FlipaClipExposureStretchGesturePlanner.transition(before, after, plan)
                        )
                    }, 220L)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    onResult(false)
                }
            }, null)
        } catch (_: RuntimeException) {
            false
        }
    }

    /**
     * Duplicates the selected final Studio frame using FlipaClip's native context menu.
     * Success requires both the structural timeline transition and a strict screenshot
     * comparison of the calibrated canvas region before/after Paste After.
     */
    fun duplicateSelectedLastFrame(onResult: (Boolean) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || isDrawingActive ||
            detectCurrentEditorMode() != "Studio"
        ) return false
        val initial = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(initial)) return false
        val selectedFrame = FlipaClipTimelineStateMatcher.selectedFrameIndex(initial) ?: return false
        val frames = FlipaClipTimelineStateMatcher.numberedFrameIndices(initial)
        if (frames.isEmpty() || frames != (1..(frames.maxOrNull() ?: 0)).toSet() ||
            selectedFrame != frames.maxOrNull()
        ) return false
        val selectedLayer = FlipaClipLayerRowMatcher.selectedLayerIndex(initial) ?: return false
        if (!FlipaClipLayerRowMatcher.hasOnlySelectedLayer(initial, selectedLayer)) return false
        // Capture the original artwork before opening the context menu. If Android
        // cannot provide a screenshot, do not perform an operation we cannot verify.
        captureStrokeVerificationImage { beforeImage ->
            if (beforeImage == null || beforeImage.isRecycled) {
                beforeImage?.let { if (!it.isRecycled) it.recycle() }
                onResult(false)
                return@captureStrokeVerificationImage
            }
            fun release(bitmap: Bitmap?) {
                bitmap?.let { if (!it.isRecycled) it.recycle() }
            }
            fun fail() {
                release(beforeImage)
                onResult(false)
            }
            val canvasBounds = normalizedCanvasBoundsFromScreenshot(beforeImage)
            if (canvasBounds == null) {
                fail()
                return@captureStrokeVerificationImage
            }

            if (isDrawingActive || detectCurrentEditorMode() != "Studio") {
                fail()
                return@captureStrokeVerificationImage
            }
            val before = refreshUiCatalog()
            if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) ||
                FlipaClipTimelineStateMatcher.selectedFrameIndex(before) != selectedFrame ||
                FlipaClipLayerRowMatcher.selectedLayerIndex(before) != selectedLayer ||
                !FlipaClipLayerRowMatcher.hasOnlySelectedLayer(before, selectedLayer)
            ) {
                fail()
                return@captureStrokeVerificationImage
            }
            val source = FlipaClipFrameDuplicateMatcher.selectedLastFrameLongClickControl(
                before, selectedFrame
            )
            val longClick = AccessibilityNodeInfo.ACTION_LONG_CLICK
            val click = AccessibilityNodeInfo.ACTION_CLICK
            if (source == null || !performLiveAccessibilityAction(source, longClick)) {
                fail()
                return@captureStrokeVerificationImage
            }

            handler.postDelayed({
                if (isDrawingActive || detectCurrentEditorMode() != "Studio") {
                    fail()
                    return@postDelayed
                }
                val copyMenu = refreshUiCatalog()
                val copy = FlipaClipFrameDuplicateMatcher.exactMenuAction(copyMenu, "Copy")
                if (copy == null || !performDetectedAction(copy.key, click)) {
                    fail()
                    return@postDelayed
                }
                handler.postDelayed({
                    if (isDrawingActive || detectCurrentEditorMode() != "Studio") {
                        fail()
                        return@postDelayed
                    }
                    val afterCopy = refreshUiCatalog()
                    val sourceAgain = FlipaClipFrameDuplicateMatcher.selectedLastFrameLongClickControl(
                        afterCopy, selectedFrame
                    )
                    if (sourceAgain == null || !performLiveAccessibilityAction(sourceAgain, longClick)) {
                        fail()
                        return@postDelayed
                    }
                    handler.postDelayed({
                        val pasteMenu = refreshUiCatalog()
                        val pasteAfter = FlipaClipFrameDuplicateMatcher.exactMenuAction(
                            pasteMenu, "Paste After"
                        )
                        if (pasteAfter == null || !performDetectedAction(pasteAfter.key, click)) {
                            fail()
                            return@postDelayed
                        }
                        handler.postDelayed({
                            val after = refreshUiCatalog()
                            val structureVerified = detectEditorMode(after) == "Studio" &&
                                FlipaClipFrameDuplicateMatcher.appendedFrameTransition(
                                    before, after, selectedFrame, selectedLayer
                                )
                            if (!structureVerified) {
                                fail()
                                return@postDelayed
                            }
                            captureStrokeVerificationImage { afterImage ->
                                val artworkVerified = try {
                                    verifyDuplicatedArtworkSimilarity(
                                        beforeImage, afterImage, canvasBounds
                                    )
                                } finally {
                                    release(beforeImage)
                                    release(afterImage)
                                }
                                onResult(structureVerified && artworkVerified)
                            }
                        }, configSafeDelay())
                    }, configSafeDelay())
                }, configSafeDelay())
            }, configSafeDelay())
        }
        return true
    }

    private fun verifyDuplicatedArtworkSimilarity(
        before: Bitmap?,
        after: Bitmap?,
        canvasBounds: FlipaClipNormalizedCanvasBounds
    ): Boolean {
        if (before == null || after == null || before.isRecycled || after.isRecycled ||
            before.width != after.width || before.height != after.height
        ) return false
        val beforePixels = IntArray(before.width * before.height)
        val afterPixels = IntArray(after.width * after.height)
        before.getPixels(beforePixels, 0, before.width, 0, 0, before.width, before.height)
        after.getPixels(afterPixels, 0, after.width, 0, 0, after.width, after.height)
        return FlipaClipArtworkSimilarityVerifier.compare(
            beforePixels, afterPixels, before.width, before.height, canvasBounds
        )?.visuallyEquivalent == true
    }

    /**
     * Runs a selected-range Group/Ungroup/Split command only in Studio after proving
     * one contiguous frame range. Success requires that same range to remain selected
     * and the timeline inventory/signature to confirm a real mutation.
     */
    fun performSelectedFrameRangeAction(
        role: FlipaClipControlRole,
        onResult: (Boolean) -> Unit
    ): Boolean {
        if (isDrawingActive || role !in setOf(
                FlipaClipControlRole.GROUP_FRAMES,
                FlipaClipControlRole.UNGROUP_FRAMES,
                FlipaClipControlRole.SPLIT_FRAMES
            )
        ) return false
        if (detectCurrentEditorMode() != "Studio") return false
        val before = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before)) return false
        val selectedRange = FlipaClipTimelineStateMatcher.selectedFrameRange(before) ?: return false
        if (selectedRange.first == selectedRange.last) return false
        val control = FlipaClipEditorLayoutProfile.forMode("Studio")
            .resolve(role, before)?.descriptor ?: return false
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        if (click !in control.actionIds || !performDetectedAction(control.key, click)) return false
        handler.postDelayed({
            if (isDrawingActive || detectCurrentEditorMode() != "Studio") {
                onResult(false)
                return@postDelayed
            }
            val after = refreshUiCatalog()
            onResult(FlipaClipTimelineStateMatcher.selectedRangeMutationTransition(
                before, after, selectedRange
            ))
        }, configSafeDelay())
        return true
    }

    /**
     * Re-resolves one descriptor against the latest complete FlipaClip snapshot and
     * current live node. All roots, intermediate nodes and the final node are recycled.
     */
    private fun performLiveAccessibilityAction(
        descriptor: FlipaClipControlDescriptor,
        actionId: Int,
        arguments: android.os.Bundle? = null
    ): Boolean {
        val snapshot = latestUiSnapshot ?: return false
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) return false
        val live = snapshot.controls.filter { it.key == descriptor.key }.singleOrNull() ?: return false
        if (!live.enabled || actionId !in live.actionIds ||
            live.hierarchyPath != descriptor.hierarchyPath || live.bounds != descriptor.bounds
        ) return false

        val path = live.hierarchyPath.split("/")
        val windowIndex = path.firstOrNull()?.removePrefix("window[")?.removeSuffix("]")?.toIntOrNull()
            ?: return false
        val roots = acquireFlipaClipRoots()
        val root: AccessibilityNodeInfo = roots.getOrNull(windowIndex) ?: run {
            roots.forEach { it.recycle() }
            return false
        }

        var node = root
        try {
            for (part in path.drop(1)) {
                val child = node.getChild(part.toIntOrNull() ?: return false) ?: return false
                if (node !== root) node.recycle()
                node = child
            }
            if (node.packageName?.toString() != FLIPACLIP_PACKAGE || !node.isVisibleToUser ||
                !node.isEnabled || node.actionList.none { it.id == actionId }
            ) return false
            val bounds = android.graphics.Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.left != live.bounds.left || bounds.top != live.bounds.top ||
                bounds.right != live.bounds.right || bounds.bottom != live.bounds.bottom
            ) return false
            return if (arguments == null) node.performAction(actionId)
            else node.performAction(actionId, arguments)
        } finally {
            if (node !== root) node.recycle()
            roots.forEach { it.recycle() }
        }
    }
    override fun onInterrupt() { cancelDrawing() }

    /** Pause at the next safe drawing-step boundary without discarding the queue. */
    fun pauseDrawing(): Boolean {
        if (!isDrawingActive || isCancelled) return false
        return pauseGate.pause()
    }

    /** Resume the saved queue continuation, or let the current step finish first. */
    fun resumeDrawing(): Boolean {
        if (!isDrawingActive || isCancelled) return false
        return pauseGate.resume()
    }

    fun cancelDrawing() {
        val finishActiveRun = isDrawingActive
        isCancelled = true
        isDrawingActive = false
        latestExecutionFailureReason = "Drawing cancelled by user."
        latestFrameExecutionResults = latestFrameExecutionResults.map { result ->
            if (result.actionOutcome == FlipaClipFrameActionOutcome.PENDING ||
                result.actionOutcome == FlipaClipFrameActionOutcome.DISPATCH_ACCEPTED
            ) {
                result.copy(
                    actionOutcome = FlipaClipFrameActionOutcome.GESTURE_CANCELLED,
                    postDrawVisualVerificationState = FlipaClipPostDrawVisualVerificationState.NOT_RUN,
                    detail = "Cancelled before the gesture completed."
                )
            } else result
        }
        pauseGate.clear()
        // Cancellation is terminal for the queue. Notify the overlay immediately rather
        // than waiting for an Android gesture callback that may never arrive.
        if (finishActiveRun) finishDrawing()
    }

    private fun isCurrentDrawingRun(onFinished: () -> Unit): Boolean =
        completionGate.isCurrent(onFinished) && isDrawingActive && !isCancelled

    private fun failDrawingStep(reason: String, onFinished: () -> Unit) {
        latestExecutionFailureReason = reason
        isCancelled = true
        finishDrawing(onFinished)
    }

    private fun finishDrawing(onFinished: () -> Unit) {
        // A late callback from a cancelled run must never consume a newer run's callback.
        if (!completionGate.isCurrent(onFinished)) return
        finishDrawing()
    }

    private fun finishDrawing() {
        val notifyFinished = completionGate.take() ?: return
        val pending = latestFrameExecutionResults.filter {
            it.actionOutcome == FlipaClipFrameActionOutcome.PENDING ||
                it.actionOutcome == FlipaClipFrameActionOutcome.DISPATCH_ACCEPTED
        }
        if (pending.isNotEmpty()) {
            val outcome = if (isCancelled) FlipaClipFrameActionOutcome.GESTURE_CANCELLED else FlipaClipFrameActionOutcome.BLOCKED
            latestFrameExecutionResults = latestFrameExecutionResults.map { result ->
                if (result.actionOutcome == FlipaClipFrameActionOutcome.PENDING ||
                    result.actionOutcome == FlipaClipFrameActionOutcome.DISPATCH_ACCEPTED
                ) {
                    result.copy(
                        actionOutcome = outcome,
                        postDrawVisualVerificationState = FlipaClipPostDrawVisualVerificationState.NOT_RUN,
                        detail = "Execution stopped before this action received a completion callback."
                    )
                } else result
            }
        }
        if (isCancelled && latestExecutionFailureReason == null) {
            latestExecutionFailureReason = "A required FlipaClip UI action failed verification; drawing stopped."
        }
        isDrawingActive = false
        pauseGate.clear()
        notifyFinished()
    }

    /**
     * Compiles a planner scene into the existing frame runner.
     * Duplicate-cel and exposure-hold semantics are rejected until live UI verification exists.
     */
    fun drawWorkflowScene(
        scene: FlipaClipSceneSpec,
        existingFrameCount: Int,
        artworkByDrawingId: Map<String, FlipaClipCelArtwork>,
        targets: FlipaClipUiTargets,
        config: FlipaClipDrawConfig,
        onProgress: (frameIndex: Int, totalFrames: Int, sceneTitle: String, phase: String) -> Unit,
        onWarning: (List<String>) -> Unit = {},
        onFinished: () -> Unit
    ) {
        val result = FlipaClipWorkflowFrameCompiler.compile(scene, existingFrameCount, artworkByDrawingId)
        val failure = when {
            config.startFromFrame != 0 -> "Workflow scene execution currently requires starting at frame 1."
            config.startFromCel != null -> "Workflow scene execution does not support a starting cel override."
            else -> null
        }
        if (failure != null || result is FlipaClipWorkflowCompileResult.Invalid) {
            isCancelled = true
            isDrawingActive = true
            val callback = completionGate.begin(onFinished)
            pauseGate.clear()
            latestFrameExecutionResults = emptyList()
            latestExecutionFailureReason = failure
                ?: (result as FlipaClipWorkflowCompileResult.Invalid).reasons.joinToString(" ")
            finishDrawing(callback)
            return
        }
        result as FlipaClipWorkflowCompileResult.Success
        if (result.warnings.isNotEmpty()) onWarning(result.warnings)
        drawFrames(result.frames, targets, config, onProgress, onFinished)
    }

    fun drawFrames(
        frames: List<AnimationFrame>,
        targets: FlipaClipUiTargets,
        config: FlipaClipDrawConfig,
        onProgress: (frameIndex: Int, totalFrames: Int, sceneTitle: String, phase: String) -> Unit,
        onFinished: () -> Unit
    ) {
        isCancelled = false
        isDrawingActive = true
        val runCompletionCallback = completionGate.begin(onFinished)
        pauseGate.clear()
        activeTool = null; activeColors.clear(); activeLayer = null
        latestFrameExecutionResults = emptyList()
        latestExecutionFailureReason = null
        if (frames.isEmpty()) {
            latestExecutionFailureReason = "No animation frames were supplied."
            isCancelled = true
            finishDrawing(runCompletionCallback)
            return
        }
        FlipaClipDrawRequestValidator.failureReason(frames, config)?.let { reason ->
            latestExecutionFailureReason = reason
            isCancelled = true
            finishDrawing(runCompletionCallback)
            return
        }

        // A calibrated target set is not safe to use until the top-centre Studio /
        // Classic selector has been identified without conflicting evidence. The
        // profile is selected from the detector's latest read-only result; Unknown
        // deliberately stops instead of guessing which editor layout is active.
        val currentSnapshot = refreshUiCatalog()
        val now = System.currentTimeMillis()
        val shotAt = latestScreenshotCapturedAtEpochMs
        val shotFresh = shotAt != null && now >= shotAt && now - shotAt <= 2_000L
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
        val currentMode = FlipaClipEditorModeDetector.detect(
            currentSnapshot, if (shotFresh) latestVisualTextDetections else emptyList(),
            metrics.widthPixels, metrics.heightPixels,
            if (shotFresh) latestFlipaClipScreenshot?.width ?: 0 else 0,
            if (shotFresh) latestFlipaClipScreenshot?.height ?: 0 else 0
        )
        if (currentSnapshot.packageName != FLIPACLIP_PACKAGE || currentSnapshot.truncated || currentMode != "Studio") {
            latestExecutionFailureReason = "A fresh FlipaClip Studio editor state could not be verified."
            finishDrawing(runCompletionCallback)
            return
        }
        val screenshot = latestFlipaClipScreenshot
        val visualTargets = if (shotFresh && screenshot != null &&
            !screenshot.isRecycled && metrics.widthPixels > 0 && metrics.heightPixels > 0
        ) {
            FlipaClipVisualTargetResolver.resolve(
                profile = latestVisualUiProfile,
                bitmapWidth = screenshot.width,
                bitmapHeight = screenshot.height,
                displayWidth = metrics.widthPixels,
                displayHeight = metrics.heightPixels
            )?.applyTo(targets)
        } else null
        if (visualTargets == null) {
            latestExecutionFailureReason = "The live FlipaClip canvas and toolbar could not be identified confidently. Keep the full Studio editor visible and retry."
            finishDrawing(runCompletionCallback)
            return
        }
        val liveRoots = acquireFlipaClipRoots()
        val (resolvedTargets, _) = FlipaClipUiAutoDetector.detectAndMerge(liveRoots, visualTargets)
        val steps = buildExecutionQueue(frames, resolvedTargets, config)
        executeStep(steps, 0, resolvedTargets, config, onProgress, runCompletionCallback)
    }

    private fun buildExecutionQueue(
        frames: List<AnimationFrame>,
        targets: FlipaClipUiTargets,
        config: FlipaClipDrawConfig
    ): List<DrawStep> {
        val queue = mutableListOf<DrawStep>()
        // Navigate to the requested starting frame only through one exact live frame/cel node.
        if (config.startFromCel?.let { it <= 0 } == true) return emptyList()
        queue.add(DrawStep.SelectFrame(config.startFromFrame.coerceIn(0, frames.lastIndex) + 1))
        config.startFromCel?.let { queue.add(DrawStep.SelectCel(it)) }
        if (config.transformActions.isNotEmpty()) {
            queue.add(DrawStep.SelectTool(FlipaClipTool.TRANSFORM))
            config.transformActions.distinct().forEach { queue.add(DrawStep.ApplyTransformAction(it)) }
        }
        val configuredToolOptions = mutableSetOf<FlipaClipTool>()
        var brushPropertiesQueued = false
        var bucketThresholdQueued = false
        if (config.brushProperties.any { (key, value) ->
                FlipaClipBrushPropertyMatcher.Property.fromConfigKey(key) == null || !value.isFinite()
            }) return emptyList()
        if (config.bucketThresholdPercent?.let { !it.isFinite() || it !in 0f..100f } == true) return emptyList()
        fun enqueueToolSelection(tool: FlipaClipTool) {
            queue.add(DrawStep.SelectTool(tool))
            config.toolOptions[tool]?.trim()?.takeIf { it.isNotEmpty() }?.let { option ->
                if (configuredToolOptions.add(tool)) queue.add(DrawStep.SelectToolOption(tool, option))
            }
            if (tool == FlipaClipTool.BRUSH && !brushPropertiesQueued) {
                config.brushProperties.toSortedMap().forEach { (key, value) ->
                    val property = FlipaClipBrushPropertyMatcher.Property.fromConfigKey(key) ?: return@forEach
                    queue.add(DrawStep.SetBrushProperty(property, value))
                }
                brushPropertiesQueued = true
            }
            if (tool == FlipaClipTool.BUCKET && !bucketThresholdQueued) {
                config.bucketThresholdPercent?.let { queue.add(DrawStep.SetBucketThreshold(it)) }
                bucketThresholdQueued = true
            }
        }
        val startIdx = config.startFromFrame.coerceIn(0, (frames.size - 1).coerceAtLeast(0))

        // Explicit layerIndex projects use the numbered FlipaClip layer stack directly.
        // Legacy projects keep their existing backgroundMode copy/paste behavior.
        val hasExplicitLayerRouting = FlipaClipLayerRouting.hasExplicitLayerRouting(frames)
        if (hasExplicitLayerRouting) {
            val requiredLayerCount = FlipaClipLayerRouting.requiredLayerCount(frames)
            if (requiredLayerCount !in 1..128) return emptyList()
            if (requiredLayerCount > 1) {
                queue.add(DrawStep.SwitchEditorMode("Classic"))
                queue.add(DrawStep.EnsureLayerCount(requiredLayerCount))
                queue.add(DrawStep.SwitchEditorMode("Studio"))
            }
            for (idx in startIdx until frames.size) {
                val frame = frames[idx]
                for (layerIndex in 1..requiredLayerCount) {
                    val content = FlipaClipLayerRouting.contentForLayer(frame, layerIndex)
                    val strokes = content.strokes
                    val fills = content.fills
                    if (strokes.isEmpty() && fills.isEmpty()) continue
                    val colorization = FlipaClipBrushStrokeColorizer.colorize(
                        strokes.filter { it.tool == FlipaClipTool.BRUSH }, fills
                    )
                    val orderedStrokes = colorization.strokes + strokes
                    queue.add(DrawStep.SwitchLayer(layerIndex))
                    if (orderedStrokes.isNotEmpty()) {
                        queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "Layer $layerIndex Brush Coloring + Linework"))
                        orderedStrokes.forEachIndexed { drawingIndex, stroke ->
                            enqueueToolSelection(stroke.tool)
                            if (config.enableAutoColorSwitch && stroke.tool == FlipaClipTool.BRUSH) {
                                queue.add(DrawStep.SelectColor(FlipaClipTool.BRUSH, stroke.colorRole))
                            }
                            val contract = FlipaClipFrameExecutionContractFactory.forStroke(
                                idx, layerIndex, drawingIndex, tool = stroke.tool
                            )
                            queue.add(DrawStep.DrawStroke(contract, stroke))
                        }
                    }
                    if (config.enableBucketFill && colorization.unmatchedFills.isNotEmpty()) {
                        queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "Optional Bucket Fallback"))
                        enqueueToolSelection(FlipaClipTool.BUCKET)
                        colorization.unmatchedFills.forEachIndexed { drawingIndex, fill ->
                            if (config.enableAutoColorSwitch) queue.add(DrawStep.SelectColor(FlipaClipTool.BUCKET, fill.colorRole))
                            val contract = FlipaClipFrameExecutionContractFactory.forFill(idx, layerIndex, drawingIndex)
                            queue.add(DrawStep.BucketFill(contract, fill))
                        }
                    }
                }
                if (idx + 1 < frames.size) {
                    queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "Add Frame"))
                    queue.add(DrawStep.ClickRole(FlipaClipControlRole.ADD_FRAME, config.nextFrameDelayMs, true))
                }
            }
            return queue
        }
        if (config.enableTwoLayerMode && frames.isNotEmpty()) {
            // Layer setup is a separate Classic-mode operation. Return to Studio only
            // after the second layer is visible in the live layer inventory.
            queue.add(DrawStep.SwitchEditorMode("Classic"))
            queue.add(DrawStep.EnsureLayerCount(2))
            queue.add(DrawStep.SwitchEditorMode("Studio"))
        } else if (frames.drop(startIdx).any { frame ->
                frame.backgroundStrokes.isNotEmpty() || frame.backgroundFills.isNotEmpty() ||
                    frame.foregroundStrokes.isNotEmpty() || frame.foregroundFills.isNotEmpty()
            }) {
            queue.add(DrawStep.SwitchLayer(1))
        }

        for (idx in startIdx until frames.size) {
            val frame = frames[idx]
            val isFirstOfScene = idx == startIdx || frames[idx - 1].sceneIndex != frame.sceneIndex

            // In COPY_PASTE_ENTIRE_FRAME mode, draw BG + FG on Frame 1 of each scene,
            // then Copy -> + -> Paste the entire frame for subsequent frames in that scene!
            val prevFrame = if (!isFirstOfScene) frames[idx - 1] else null
            val sameBgAsPrev = prevFrame != null && prevFrame.backgroundStrokes == frame.backgroundStrokes
            val sameWholeFrameAsPrev = sameBgAsPrev && prevFrame != null && prevFrame.foregroundStrokes == frame.foregroundStrokes

            val skipRedrawEntireFrame = when (config.backgroundMode) {
                BackgroundMode.COPY_PASTE_ENTIRE_FRAME -> !isFirstOfScene
                BackgroundMode.SMART_AUTO -> sameWholeFrameAsPrev
                else -> false
            }

            val drawBgNow = !skipRedrawEntireFrame && when (config.backgroundMode) {
                BackgroundMode.SMART_AUTO -> !sameBgAsPrev
                BackgroundMode.EVERY_FRAME -> true
                BackgroundMode.FIRST_FRAME_ONLY,
                BackgroundMode.COPY_PASTE_LAYER,
                BackgroundMode.COPY_PASTE_ENTIRE_FRAME -> isFirstOfScene
            }

            val backgroundColorization = if (drawBgNow) FlipaClipBrushStrokeColorizer.colorize(
                frame.backgroundStrokes.filter { it.tool == FlipaClipTool.BRUSH }, frame.backgroundFills
            ) else BrushStrokeColorizationResult(emptyList(), emptyList())
            val backgroundPaintStrokes = backgroundColorization.strokes + if (drawBgNow) frame.backgroundStrokes else emptyList()
            if (backgroundPaintStrokes.isNotEmpty()) {
                if (config.enableTwoLayerMode) queue.add(DrawStep.SwitchLayer(1))
                queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "BG Brush Coloring + Linework"))
                backgroundPaintStrokes.forEachIndexed { drawingIndex, stroke ->
                    enqueueToolSelection(stroke.tool)
                    if (config.enableAutoColorSwitch && stroke.tool == FlipaClipTool.BRUSH) {
                        queue.add(DrawStep.SelectColor(FlipaClipTool.BRUSH, stroke.colorRole))
                    }
                    val contract = FlipaClipFrameExecutionContractFactory.forStroke(
                        idx, 1, drawingIndex, "background", stroke.tool
                    )
                    queue.add(DrawStep.DrawStroke(contract, stroke))
                }
            }
            if (drawBgNow && config.enableBucketFill && backgroundColorization.unmatchedFills.isNotEmpty()) {
                if (config.enableTwoLayerMode && frame.backgroundStrokes.isEmpty()) queue.add(DrawStep.SwitchLayer(1))
                queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "Optional BG Bucket Fallback"))
                enqueueToolSelection(FlipaClipTool.BUCKET)
                backgroundColorization.unmatchedFills.forEachIndexed { drawingIndex, fill ->
                    if (config.enableAutoColorSwitch) queue.add(DrawStep.SelectColor(FlipaClipTool.BUCKET, fill.colorRole))
                    val contract = FlipaClipFrameExecutionContractFactory.forFill(idx, 1, drawingIndex, "background")
                    queue.add(DrawStep.BucketFill(contract, fill))
                }
            }

            val foregroundColorization = if (!skipRedrawEntireFrame) FlipaClipBrushStrokeColorizer.colorize(
                frame.foregroundStrokes.filter { it.tool == FlipaClipTool.BRUSH }, frame.foregroundFills
            ) else BrushStrokeColorizationResult(emptyList(), emptyList())
            val foregroundPaintStrokes = foregroundColorization.strokes + if (!skipRedrawEntireFrame) frame.foregroundStrokes else emptyList()
            if (foregroundPaintStrokes.isNotEmpty()) {
                if (config.enableTwoLayerMode) queue.add(DrawStep.SwitchLayer(2))
                queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "FG Brush Coloring + Linework"))
                foregroundPaintStrokes.forEachIndexed { drawingIndex, stroke ->
                    val layerIndex = if (config.enableTwoLayerMode) 2 else 1
                    enqueueToolSelection(stroke.tool)
                    if (config.enableAutoColorSwitch && stroke.tool == FlipaClipTool.BRUSH) {
                        queue.add(DrawStep.SelectColor(FlipaClipTool.BRUSH, stroke.colorRole))
                    }
                    val contract = FlipaClipFrameExecutionContractFactory.forStroke(
                        idx, layerIndex, drawingIndex, "foreground", stroke.tool
                    )
                    queue.add(DrawStep.DrawStroke(contract, stroke))
                }
            }
            if (!skipRedrawEntireFrame && config.enableBucketFill && foregroundColorization.unmatchedFills.isNotEmpty()) {
                if (config.enableTwoLayerMode && frame.foregroundStrokes.isEmpty()) queue.add(DrawStep.SwitchLayer(2))
                queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "Optional FG Bucket Fallback"))
                enqueueToolSelection(FlipaClipTool.BUCKET)
                foregroundColorization.unmatchedFills.forEachIndexed { drawingIndex, fill ->
                    if (config.enableAutoColorSwitch) queue.add(DrawStep.SelectColor(FlipaClipTool.BUCKET, fill.colorRole))
                    val layerIndex = if (config.enableTwoLayerMode) 2 else 1
                    val contract = FlipaClipFrameExecutionContractFactory.forFill(idx, layerIndex, drawingIndex, "foreground")
                    queue.add(DrawStep.BucketFill(contract, fill))
                }
            }

            if (idx + 1 < frames.size) {
                val nextSameScene = frames[idx + 1].sceneIndex == frame.sceneIndex
                val nextFrame = frames[idx + 1]
                val nextReusesBg = nextSameScene && nextFrame.backgroundStrokes == frame.backgroundStrokes
                val shouldCopyPaste = nextSameScene && (
                    config.backgroundMode == BackgroundMode.COPY_PASTE_LAYER ||
                        config.backgroundMode == BackgroundMode.COPY_PASTE_ENTIRE_FRAME ||
                        (config.backgroundMode == BackgroundMode.SMART_AUTO && nextReusesBg)
                    )
                if (shouldCopyPaste) {
                    if (config.enableTwoLayerMode && config.backgroundMode != BackgroundMode.COPY_PASTE_ENTIRE_FRAME) {
                        queue.add(DrawStep.SwitchLayer(1))
                    }
                    queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "Copy+Add Frame+Paste"))
                    queue.add(DrawStep.ClickRole(FlipaClipControlRole.COPY, 150L, false))
                    queue.add(DrawStep.ClickRole(FlipaClipControlRole.ADD_FRAME, config.nextFrameDelayMs, true))
                    queue.add(DrawStep.ClickRole(FlipaClipControlRole.PASTE, 180L, true))
                } else {
                    queue.add(DrawStep.ReportProgress(idx, frames.size, frame.sceneTitle, "Add Frame"))
                    queue.add(DrawStep.ClickRole(FlipaClipControlRole.ADD_FRAME, config.nextFrameDelayMs, true))
                }
            }
        }
        return queue
    }

    private fun executeStep(
        steps: List<DrawStep>,
        index: Int,
        targets: FlipaClipUiTargets,
        config: FlipaClipDrawConfig,
        onProgress: (Int, Int, String, String) -> Unit,
        onFinished: () -> Unit
    ) {
        if (!completionGate.isCurrent(onFinished)) return
        if (isCancelled || !isDrawingActive) { finishDrawing(onFinished); return }
        if (pauseGate.holdIfPaused {
                executeStep(steps, index, targets, config, onProgress, onFinished)
            }) return
        if (index >= steps.size) { finishDrawing(onFinished); return }

        when (val step = steps[index]) {
            is DrawStep.ReportProgress -> {
                onProgress(step.frameIndex, step.totalFrames, step.sceneTitle, step.phase)
                executeStep(steps, index + 1, targets, config, onProgress, onFinished)
            }
            is DrawStep.SwitchEditorMode -> {
                switchEditorMode(step.destination, isCurrent = { isCurrentDrawingRun(onFinished) }) { switched ->
                    if (!isCurrentDrawingRun(onFinished)) return@switchEditorMode
                    if (switched) {
                        executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    } else {
                        failDrawingStep(
                            "Could not switch FlipaClip into " + step.destination + " mode and verify the editor transition.",
                            onFinished
                        )
                    }
                }
            }
            is DrawStep.EnsureLayerCount -> {
                ensureLayerCountLive(step.requiredCount, isCurrent = { isCurrentDrawingRun(onFinished) }) { ensured ->
                    if (!isCurrentDrawingRun(onFinished)) return@ensureLayerCountLive
                    if (ensured) {
                        activeLayer = null
                        executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    } else {
                        failDrawingStep(
                            "Could not verify that FlipaClip has " + step.requiredCount + " layers after layer setup.",
                            onFinished
                        )
                    }
                }
            }
            is DrawStep.SwitchLayer -> {
                val layerIndex = step.layerIndex
                selectStudioLayerLive(layerIndex, isCurrent = { isCurrentDrawingRun(onFinished) }) { selected ->
                    if (!isCurrentDrawingRun(onFinished)) return@selectStudioLayerLive
                    if (selected) {
                        activeLayer = step.layerIndex
                        executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    } else {
                        latestExecutionFailureReason = "Could not prove that FlipaClip layer " + layerIndex + " was selected."
                        isCancelled = true
                        finishDrawing(onFinished)
                    }
                }
            }
            is DrawStep.SelectFrame -> {
                val before = refreshUiCatalog()
                val selectedBefore = FlipaClipTimelineStateMatcher.selectedFrameIndex(before)
                val frameInventoryBefore = FlipaClipTimelineStateMatcher.numberedFrameIndices(before)
                if (detectCurrentEditorMode() != "Studio" ||
                    !FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) ||
                    selectedBefore == null ||
                    step.frameNumber !in frameInventoryBefore
                ) {
                    latestExecutionFailureReason = "Could not verify a fresh FlipaClip Studio frame inventory and selection before frame navigation."
                    isCancelled = true
                    finishDrawing(onFinished)
                } else if (selectedBefore == step.frameNumber) {
                    executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                } else {
                    val target = FlipaClipTimelineStateMatcher.frameControl(before, step.frameNumber)
                    val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                    if (target == null || click !in target.actionIds ||
                        !performDetectedAction(target.key, click)
                    ) {
                        latestExecutionFailureReason =
                            "Could not uniquely resolve an enabled frame/cel control for frame " + step.frameNumber + "."
                        isCancelled = true
                        finishDrawing(onFinished)
                    } else handler.postDelayed({
                        if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                            val after = refreshUiCatalog()
                        val selectedAfter = FlipaClipTimelineStateMatcher.selectedFrameIndex(after)
                        val verified = selectedAfter == step.frameNumber &&
                            FlipaClipTimelineStateMatcher.numberedFrameIndices(after) == frameInventoryBefore &&
                            FlipaClipTimelineStateMatcher.selectedFrameChanged(before, after) &&
                            detectCurrentEditorMode() == "Studio" &&
                            FlipaClipUiSnapshotGuard.isFreshFlipaClip(after)
                        if (verified) {
                            executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                        } else {
                            latestExecutionFailureReason =
                                "Frame navigation was dispatched but frame " + step.frameNumber +
                                    " was not independently verified; the frame inventory must remain unchanged."
                            isCancelled = true
                            finishDrawing(onFinished)
                        }
                    }, config.toolSwitchDelayMs.coerceAtLeast(180L))
                }
            }
            is DrawStep.SelectCel -> {
                val before = refreshUiCatalog()
                val selectedBefore = FlipaClipTimelineStateMatcher.selectedCelIndex(before)
                val selectedFrameBefore = FlipaClipTimelineStateMatcher.selectedFrameIndex(before)
                val celInventoryBefore = FlipaClipTimelineStateMatcher.numberedCelIndices(before)
                if (detectCurrentEditorMode() != "Studio" ||
                    !FlipaClipUiSnapshotGuard.isFreshFlipaClip(before) ||
                    selectedFrameBefore == null ||
                    step.celNumber !in celInventoryBefore
                ) {
                    latestExecutionFailureReason =
                        "Could not verify a unique FlipaClip Studio frame and requested cel before cel navigation."
                    isCancelled = true
                    finishDrawing(onFinished)
                } else if (selectedBefore == step.celNumber) {
                    executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                } else {
                    val target = FlipaClipTimelineStateMatcher.celControl(before, step.celNumber)
                    val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                    if (target == null || click !in target.actionIds ||
                        !performDetectedAction(target.key, click)
                    ) {
                        latestExecutionFailureReason =
                            "Could not uniquely resolve an enabled cel control for cel " + step.celNumber + "."
                        isCancelled = true
                        finishDrawing(onFinished)
                    } else handler.postDelayed({
                        if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                            val after = refreshUiCatalog()
                        val transitionFailure =
                            FlipaClipTimelineStateMatcher.celSelectionTransitionFailureReason(
                                before, after, step.celNumber, selectedFrameBefore
                            )
                        val verified = transitionFailure == null &&
                            detectCurrentEditorMode() == "Studio"
                        if (verified) {
                            executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                        } else {
                            latestExecutionFailureReason = transitionFailure
                                ?: "Cel navigation was dispatched but the FlipaClip Studio editor state could not be verified."
                            isCancelled = true
                            finishDrawing(onFinished)
                        }
                    }, config.toolSwitchDelayMs.coerceAtLeast(180L))
                }
            }
            is DrawStep.SelectTool -> {
                val selectedRole = when (step.tool) {
                    FlipaClipTool.BRUSH -> FlipaClipControlRole.BRUSH
                    FlipaClipTool.ERASER -> FlipaClipControlRole.ERASER
                    FlipaClipTool.BUCKET -> FlipaClipControlRole.FILL
                    FlipaClipTool.LASSO -> FlipaClipControlRole.LASSO
                    FlipaClipTool.TEXT -> FlipaClipControlRole.TEXT
                    FlipaClipTool.TRANSFORM -> FlipaClipControlRole.TRANSFORM
                    FlipaClipTool.SMUDGE -> FlipaClipControlRole.SMUDGE
                    FlipaClipTool.BLUR -> FlipaClipControlRole.BLUR
                    FlipaClipTool.MORE_TOOLS, FlipaClipTool.LAYER_PANEL -> null
                }
                val cachedToolStillSelected = activeTool == step.tool &&
                    (selectedRole == null ||
                        (detectCurrentEditorMode() == "Studio" &&
                            FlipaClipToolSelectionMatcher.isSelected(
                                refreshUiCatalog(), selectedRole
                            )))
                if (cachedToolStillSelected) {
                    executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                } else {
                    // The toolbar can change after a mode switch or external user action.
                    // Never trust the cached tool alone: re-enter the normal live selection flow.
                    if (activeTool == step.tool) activeTool = null
                    val isMoreToolsSelection = step.tool == FlipaClipTool.SMUDGE || step.tool == FlipaClipTool.BLUR
                    if (!isMoreToolsSelection) {
                        val role = when (step.tool) {
                            FlipaClipTool.BRUSH -> FlipaClipControlRole.BRUSH
                            FlipaClipTool.ERASER -> FlipaClipControlRole.ERASER
                            FlipaClipTool.BUCKET -> FlipaClipControlRole.FILL
                            FlipaClipTool.LASSO -> FlipaClipControlRole.LASSO
                            FlipaClipTool.TEXT -> FlipaClipControlRole.TEXT
                            FlipaClipTool.MORE_TOOLS -> FlipaClipControlRole.MORE_TOOLS
                            FlipaClipTool.LAYER_PANEL -> FlipaClipControlRole.LAYER_PANEL
                            FlipaClipTool.TRANSFORM -> FlipaClipControlRole.TRANSFORM
                            FlipaClipTool.SMUDGE, FlipaClipTool.BLUR -> null
                        }
                        if (role == null || !clickLiveRole("Studio", role)) {
                            failDrawingStep(
                                "Could not resolve or select " + step.tool + " as a unique live Studio toolbar control.",
                                onFinished
                            )
                        } else handler.postDelayed({
                            if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                                val selected = FlipaClipEditorLayoutProfile.forMode("Studio")
                                .resolve(role, refreshUiCatalog())?.descriptor
                                ?.let { it.selected || it.checked } == true
                            if (selected) {
                                activeTool = step.tool
                                executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                            } else {
                                failDrawingStep(
                                    "FlipaClip did not expose a selected state for " + step.tool + " after the toolbar action.",
                                    onFinished
                                )
                            }
                        }, config.toolSwitchDelayMs)
                    } else {
                        // Smudge and Blur live inside More Tools. Closing that menu is not
                        // enough: continue only after the dedicated toolbar role is selected.
                        val expectedLabel = if (step.tool == FlipaClipTool.SMUDGE) "smudge" else "blur"
                        val selectedRole = if (step.tool == FlipaClipTool.SMUDGE) {
                            FlipaClipControlRole.SMUDGE
                        } else {
                            FlipaClipControlRole.BLUR
                        }
                        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                        fun failSelection(reason: String) {
                            latestExecutionFailureReason = reason
                            isCancelled = true
                            finishDrawing(onFinished)
                        }
                        fun completeSelection() {
                            if (FlipaClipToolSelectionMatcher.isSelected(refreshUiCatalog(), selectedRole)) {
                                activeTool = step.tool
                                executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                            } else {
                                failSelection("FlipaClip did not expose a verified selected state for " + expectedLabel + ".")
                            }
                        }
                        fun clickToolItemAfterMenuVerified() {
                            val live = refreshUiCatalog()
                            if (FlipaClipMoreToolsMatcher.menuState(live) != FlipaClipMoreToolsMenuState.OPEN) {
                                failSelection("More Tools did not expose a positively verified open state.")
                                return
                            }
                            val item = FlipaClipMoreToolsMatcher.findToolItem(live, expectedLabel)
                            if (item == null || !performDetectedAction(item.key, click)) {
                                failSelection("Could not uniquely resolve the live " + expectedLabel + " menu item.")
                                return
                            }
                            handler.postDelayed({
                                if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                                    if (!FlipaClipToolSelectionMatcher.isSelected(refreshUiCatalog(), selectedRole)) {
                                    failSelection("The " + expectedLabel + " action was dispatched but selection was not verified.")
                                    return@postDelayed
                                }
                                val after = refreshUiCatalog()
                                when (FlipaClipMoreToolsMatcher.menuState(after)) {
                                    FlipaClipMoreToolsMenuState.OPEN -> {
                                        // Close only when the toggle explicitly reports OPEN.
                                        val liveToggle = FlipaClipMoreToolsMatcher.findToggle(after)
                                        if (liveToggle == null || !performDetectedAction(liveToggle.key, click)) {
                                            failSelection("The selected tool is verified, but the explicitly open More Tools menu could not be closed.")
                                        } else handler.postDelayed({
                                            if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                                                val closed = FlipaClipMoreToolsMatcher.menuState(refreshUiCatalog()) ==
                                                FlipaClipMoreToolsMenuState.CLOSED
                                            if (closed) completeSelection()
                                            else failSelection("More Tools closure was not verified.")
                                        }, config.toolSwitchDelayMs)
                                    }
                                    FlipaClipMoreToolsMenuState.CLOSED,
                                    FlipaClipMoreToolsMenuState.UNKNOWN -> completeSelection()
                                }
                            }, config.toolSwitchDelayMs + 120L)
                        }
                        val initial = refreshUiCatalog()
                        when (FlipaClipMoreToolsMatcher.menuState(initial)) {
                            FlipaClipMoreToolsMenuState.OPEN -> clickToolItemAfterMenuVerified()
                            FlipaClipMoreToolsMenuState.CLOSED -> {
                                val toggle = FlipaClipMoreToolsMatcher.findToggle(initial)
                                if (toggle == null || !performDetectedAction(toggle.key, click)) {
                                    failSelection("Could not open the positively verified closed More Tools menu.")
                                } else handler.postDelayed({
                                    if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                                        clickToolItemAfterMenuVerified()
                                }, config.toolSwitchDelayMs + 100L)
                            }
                            FlipaClipMoreToolsMenuState.UNKNOWN ->
                                failSelection("More Tools visibility is ambiguous; refusing to toggle it blindly.")
                        }
                    }
                }
            }
            is DrawStep.SelectToolOption -> {
                // Double-tap the semantic parent to open options; choose the option;
                // tap the SAME parent again to close, then verify the panel is dismissed.
                val parentRole = when (step.parentTool) {
                    FlipaClipTool.BRUSH -> FlipaClipControlRole.BRUSH
                    FlipaClipTool.BUCKET -> FlipaClipControlRole.FILL
                    FlipaClipTool.ERASER -> FlipaClipControlRole.ERASER
                    FlipaClipTool.LASSO -> FlipaClipControlRole.LASSO
                    FlipaClipTool.TEXT -> FlipaClipControlRole.TEXT
                    FlipaClipTool.MORE_TOOLS -> FlipaClipControlRole.MORE_TOOLS
                    FlipaClipTool.LAYER_PANEL -> FlipaClipControlRole.LAYER_PANEL
                    FlipaClipTool.TRANSFORM -> null
                    FlipaClipTool.SMUDGE, FlipaClipTool.BLUR -> null
                }
                val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
                val parentBaseline = refreshUiCatalog()
                val parentBefore = parentRole?.let {
                    FlipaClipEditorLayoutProfile.forMode("Studio").resolve(it, parentBaseline)?.descriptor
                }
                if (parentRole == null || parentBefore == null ||
                    click !in parentBefore.actionIds || !performDetectedAction(parentBefore.key, click)
                ) {
                    failDrawingStep(
                        "Could not open " + step.parentTool + " options: the live parent control was missing, ambiguous, or not actionable.",
                        onFinished
                    )
                } else handler.postDelayed({
                    if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                        if (!clickLiveRole("Studio", parentRole)) {
                        failDrawingStep(
                            "Could not reopen or close " + step.parentTool + " options through the same live parent control.",
                            onFinished
                        )
                    } else handler.postDelayed({
                        if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                            val optionSnapshot = refreshUiCatalog()
                        val option = if (step.parentTool == FlipaClipTool.BRUSH) {
                            FlipaClipBrushPresetMatcher.findPreset(optionSnapshot, step.optionLabel)
                        } else {
                            FlipaClipToolOptionMatcher.findEnabledOption(optionSnapshot, step.optionLabel)
                        }
                        if (option == null || !performDetectedAction(option.key, click)) {
                            failDrawingStep(
                                "Could not uniquely resolve and activate " + step.optionLabel + " in " + step.parentTool + " options.",
                                onFinished
                            )
                        } else handler.postDelayed({
                            if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                                val presetVerified = step.parentTool != FlipaClipTool.BRUSH ||
                                FlipaClipBrushPresetMatcher.isSelected(
                                    refreshUiCatalog(), step.optionLabel
                                )
                            if (!presetVerified) {
                                isCancelled = true
                                latestExecutionFailureReason =
                                    "Brush preset was clicked but selected state could not be verified."
                                finishDrawing(onFinished)
                                return@postDelayed
                            }
                            if (!clickLiveRole("Studio", parentRole)) {
                                failDrawingStep(
                                    "Could not close " + step.parentTool + " options through the original parent control.",
                                    onFinished
                                )
                            } else handler.postDelayed({
                                if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                                    val closedSnapshot = refreshUiCatalog()
                                val stillOpen = FlipaClipToolOptionMatcher.findEnabledOption(
                                    closedSnapshot, step.optionLabel
                                ) != null || (step.parentTool == FlipaClipTool.BRUSH &&
                                    FlipaClipBrushPresetMatcher.findPreset(closedSnapshot, step.optionLabel) != null)
                                val parentReturned = FlipaClipToolOptionTransitionMatcher.hasReturnedToParent(
                                    parentBaseline, closedSnapshot, parentRole
                                )
                                if (stillOpen || !parentReturned) {
                                    isCancelled = true
                                    latestExecutionFailureReason =
                                        "Tool options did not return to the original parent control state."
                                    finishDrawing(onFinished)
                                } else {
                                    activeTool = step.parentTool
                                    executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                                }
                            }, config.toolSwitchDelayMs)
                        }, config.toolSwitchDelayMs + 120L)
                    }, config.toolSwitchDelayMs + 120L)
                }, 130L)
            }
            is DrawStep.SetBrushProperty -> {
                setBrushPropertyLive(step.property, step.value, config.toolSwitchDelayMs, isCurrent = { isCurrentDrawingRun(onFinished) }) { applied ->
                    if (!isCurrentDrawingRun(onFinished)) return@setBrushPropertyLive
                    if (applied) executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    else {
                        latestExecutionFailureReason =
                            "Brush ${step.property.configKey} could not be applied and verified. Check that FlipaClip exposes one fresh, labelled numeric slider and that the Brush options panel can be restored."
                        isCancelled = true
                        finishDrawing(onFinished)
                    }
                }
            }
            is DrawStep.SetBucketThreshold -> {
                setBucketThresholdLive(step.percent, config.toolSwitchDelayMs, isCurrent = { isCurrentDrawingRun(onFinished) }) { applied ->
                    if (!isCurrentDrawingRun(onFinished)) return@setBucketThresholdLive
                    if (applied) executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    else {
                        latestExecutionFailureReason =
                            "Bucket threshold could not be applied and verified. This path requires one fresh, labelled 0–100 numeric slider with ACTION_SET_PROGRESS; continuous hold-drag is not supported."
                        isCancelled = true
                        finishDrawing(onFinished)
                    }
                }
            }
            is DrawStep.ApplyTransformAction -> {
                applyTransformActionLive(step.action, targets.canvasRect, config.toolSwitchDelayMs, isCurrent = { isCurrentDrawingRun(onFinished) }) { applied ->
                    if (!isCurrentDrawingRun(onFinished)) return@applyTransformActionLive
                    if (applied) executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    else {
                        latestExecutionFailureReason =
                            "Transform action ${step.action.name} was not visually verified; drawing stopped."
                        isCancelled = true
                        finishDrawing(onFinished)
                    }
                }
            }
            is DrawStep.SelectColor -> {
                if (activeColors.isSelected(step.tool, step.role)) {
                    executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                } else if (activeTool != step.tool) {
                    failDrawingStep(
                        "Color " + step.role + " cannot be selected because " + step.tool + " is not the active FlipaClip tool.",
                        onFinished
                    )
                } else {
                    selectColorLive(step.role, config.toolSwitchDelayMs, isCurrent = { isCurrentDrawingRun(onFinished) }) { selected ->
                        if (!isCurrentDrawingRun(onFinished)) return@selectColorLive
                        if (selected) {
                            activeColors.recordSelected(step.tool, step.role)
                            executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                        } else {
                            failDrawingStep(
                                "Could not select and verify the " + step.role + " palette swatch for " + step.tool + ".",
                                onFinished
                            )
                        }
                    }
                }
            }
            is DrawStep.DrawStroke -> {
                val targetFailure = verifyDrawingToolSelection(step.stroke.tool)
                    ?: verifyFrameExecutionTarget(step.contract)
                if (targetFailure != null) {
                    recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.BLOCKED,
                        FlipaClipPostDrawVisualVerificationState.NOT_RUN, targetFailure)
                    latestExecutionFailureReason = targetFailure
                    isCancelled = true
                    finishDrawing(onFinished)
                    return
                }
                recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.PENDING,
                    FlipaClipPostDrawVisualVerificationState.NOT_RUN, null)
                val stroke = step.stroke
                if (stroke.points.size < 2) {
                    recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.SKIPPED,
                        FlipaClipPostDrawVisualVerificationState.NOT_RUN, "Stroke has fewer than two points.")
                    executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    return
                }
                val normalizedPoints = stroke.points.map { FlipaClipStrokePoint(it.x, it.y) }
                if (stroke.tool == FlipaClipTool.LASSO && !FlipaClipLassoPathValidator.isValidPolygon(normalizedPoints)) {
                    val reason = "Lasso requires at least three distinct, non-collinear points forming a polygon."
                    recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.BLOCKED, FlipaClipPostDrawVisualVerificationState.NOT_RUN, reason)
                    latestExecutionFailureReason = reason; isCancelled = true; finishDrawing(onFinished); return
                }
                val geometry = FlipaClipStrokeGeometryBuilder.build(normalizedPoints)
                if (geometry.segments.isEmpty()) {
                    recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.SKIPPED,
                        FlipaClipPostDrawVisualVerificationState.NOT_RUN, "Stroke collapsed to fewer than two distinct points.")
                    executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                    return
                }
                val path = FlipaClipStrokePathRenderer.toPath(geometry, targets.canvasRect).apply {
                    if (stroke.tool == FlipaClipTool.LASSO) close()
                }
                val duration = FlipaClipStrokeTiming.durationMs(
                    geometry = geometry,
                    canvasWidthPx = targets.canvasRect.width(),
                    canvasHeightPx = targets.canvasRect.height(),
                    requestedDurationMs = stroke.durationMs,
                    speedScale = config.strokeSpeedScale
                )
                val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, duration)).build()
                // Capture immediately before the gesture. After completion, compare only the
                // canvas pixels; a changed canvas is evidence of a visible write, not of art quality.
                captureStrokeVerificationImage { beforeImage ->
                    // The before-image belongs to this gesture callback chain. Release it on
                    // every terminal path, including cancellation, dispatch rejection and
                    // inconclusive/failed post-gesture verification.
                    fun releaseBeforeImage() {
                        beforeImage?.let { if (!it.isRecycled) it.recycle() }
                    }
                    if (!isCurrentDrawingRun(onFinished)) {
                        releaseBeforeImage()
                        return@captureStrokeVerificationImage
                    }
                    val accepted = try {
                        dispatchGesture(gesture, object : GestureResultCallback() {
                            override fun onCompleted(gestureDescription: GestureDescription?) {
                                if (!isCurrentDrawingRun(onFinished)) {
                                    releaseBeforeImage()
                                    return
                                }
                                handler.postDelayed({
                                   if (!isCurrentDrawingRun(onFinished)) {
                                        releaseBeforeImage()
                                        return@postDelayed
                                    }
                                    captureStrokeVerificationImage { afterImage ->
                                        if (!isCurrentDrawingRun(onFinished)) {
                                            releaseBeforeImage()
                                            afterImage?.let { if (!it.isRecycled) it.recycle() }
                                            return@captureStrokeVerificationImage
                                        }
                                        val verification = try {
                                            verifyVisibleCanvasChange(
                                                beforeImage, afterImage, targets.canvasRect
                                            )
                                        } catch (_: RuntimeException) {
                                            FlipaClipPostDrawVisualVerificationState.UNAVAILABLE
                                        } finally {
                                            releaseBeforeImage()
                                            afterImage?.let { if (!it.isRecycled) it.recycle() }
                                        }
                                        fun continueAfterStroke(state: FlipaClipPostDrawVisualVerificationState, detail: String) {
                                            if (!isCurrentDrawingRun(onFinished)) return
                                            recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.GESTURE_COMPLETED, state, detail)
                                            if (state != FlipaClipPostDrawVisualVerificationState.VERIFIED) {
                                                latestExecutionFailureReason = detail; isCancelled = true; finishDrawing(onFinished)
                                            } else handler.postDelayed({ if (!isCurrentDrawingRun(onFinished)) return@postDelayed
executeStep(steps, index + 1, targets, config, onProgress, onFinished) }, config.strokeGapMs)
                                        }
                                        if (stroke.tool == FlipaClipTool.LASSO) {
                                            if (verification != FlipaClipPostDrawVisualVerificationState.VERIFIED) {
                                                continueAfterStroke(FlipaClipPostDrawVisualVerificationState.UNAVAILABLE, "Lasso gesture completed, but no visible selection boundary change was detected.")
                                            } else verifyLassoSelectionLive(config.toolSwitchDelayMs, isCurrent = { isCurrentDrawingRun(onFinished) }) { selected ->
                                                if (!isCurrentDrawingRun(onFinished)) return@verifyLassoSelectionLive
                                                if (selected) continueAfterStroke(FlipaClipPostDrawVisualVerificationState.VERIFIED,
                                                    "Closed Lasso path changed the canvas selection boundary; Transform was selected and exact Flip Horizontal, Flip Vertical, and Delete Selection actions were exposed.")
                                                else continueAfterStroke(FlipaClipPostDrawVisualVerificationState.UNAVAILABLE,
                                                    "Lasso path was dispatched, but active selection could not be proven from live Transform controls.")
                                            }
                                        } else {
                                            val detail = if (verification == FlipaClipPostDrawVisualVerificationState.VERIFIED)
                                                "Visible pixel change detected inside the active canvas. This verifies a canvas write only, not drawing accuracy or illustration quality."
                                            else "Gesture callback completed, but a visible canvas change could not be confirmed; screenshot comparison was unavailable or inconclusive."
                                            continueAfterStroke(verification, detail)
                                        }
                                    }
                                }, 140L)
                            }

                            override fun onCancelled(gestureDescription: GestureDescription?) {
                                releaseBeforeImage()
                                if (!isCurrentDrawingRun(onFinished)) return
                                val reason = "Android cancelled the stroke gesture."
                                recordFrameExecutionResult(
                                    step.contract,
                                    FlipaClipFrameActionOutcome.GESTURE_CANCELLED,
                                    FlipaClipPostDrawVisualVerificationState.NOT_RUN,
                                    reason
                                )
                                latestExecutionFailureReason = reason
                                isCancelled = true
                                finishDrawing(onFinished)
                            }
                        }, null)
                    } catch (_: RuntimeException) {
                        false
                    }
                    if (accepted && isCurrentDrawingRun(onFinished)) {
                        recordFrameExecutionResult(
                            step.contract,
                            FlipaClipFrameActionOutcome.DISPATCH_ACCEPTED,
                            FlipaClipPostDrawVisualVerificationState.NOT_RUN,
                            "Android accepted the stroke gesture dispatch; the completion callback is pending."
                        )
                    }
                    if (!accepted) {
                        releaseBeforeImage()
                        val reason = "Android rejected the stroke gesture dispatch."
                        recordFrameExecutionResult(
                            step.contract,
                            FlipaClipFrameActionOutcome.DISPATCH_REJECTED,
                            FlipaClipPostDrawVisualVerificationState.NOT_RUN,
                            reason
                        )
                        latestExecutionFailureReason = reason
                        isCancelled = true
                        finishDrawing(onFinished)
                    }
                }
            }
            is DrawStep.BucketFill -> {
                val targetFailure = verifyDrawingToolSelection(FlipaClipTool.BUCKET)
                    ?: verifyFrameExecutionTarget(step.contract)
                if (targetFailure != null) {
                    recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.BLOCKED,
                        FlipaClipPostDrawVisualVerificationState.NOT_RUN, targetFailure)
                    latestExecutionFailureReason = targetFailure
                    isCancelled = true
                    finishDrawing(onFinished)
                    return
                }
                recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.PENDING,
                    FlipaClipPostDrawVisualVerificationState.NOT_RUN, null)
                // Bucket fills are verified with the same private, downscaled canvas
                // comparison used for brush strokes. A changed canvas proves only a visible
                // write; it does not prove that the intended region or color was correct.
                captureStrokeVerificationImage { beforeImage ->
                    fun releaseBeforeImage() {
                        beforeImage?.let { if (!it.isRecycled) it.recycle() }
                    }
                    if (!isCurrentDrawingRun(onFinished)) {
                        releaseBeforeImage()
                        return@captureStrokeVerificationImage
                    }
                    tapPoint(
                        mapPoint(step.fill.point, targets.canvasRect),
                        isCurrent = { isCurrentDrawingRun(onFinished) },
                        onDone = {
                            if (!isCurrentDrawingRun(onFinished)) {
                                releaseBeforeImage()
                                return@tapPoint
                            }
                            handler.postDelayed({
                                if (!isCurrentDrawingRun(onFinished)) {
                                            releaseBeforeImage()
                                    return@postDelayed
                                }
                                captureStrokeVerificationImage { afterImage ->
                                    if (!isCurrentDrawingRun(onFinished)) {
                                            releaseBeforeImage()
                                        afterImage?.let { if (!it.isRecycled) it.recycle() }
                                        return@captureStrokeVerificationImage
                                    }
                                    val verification = try {
                                        verifyVisibleCanvasChange(
                                            beforeImage, afterImage, targets.canvasRect
                                        )
                                    } catch (_: RuntimeException) {
                                        FlipaClipPostDrawVisualVerificationState.UNAVAILABLE
                                    } finally {
                                        releaseBeforeImage()
                                        afterImage?.let { if (!it.isRecycled) it.recycle() }
                                    }
                                    val detail = if (
                                        verification == FlipaClipPostDrawVisualVerificationState.VERIFIED
                                    ) {
                                        "Fill tap completed and a visible pixel change was detected inside the active canvas. This confirms a canvas write only, not correct region selection, color, or artwork quality."
                                    } else {
                                        "Fill tap completed, but a visible canvas change could not be confirmed; screenshot comparison was unavailable or inconclusive."
                                    }
                                    recordFrameExecutionResult(
                                        step.contract,
                                        FlipaClipFrameActionOutcome.GESTURE_COMPLETED,
                                        verification,
                                        detail
                                    )
                                    handler.postDelayed({
                                        if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                                            executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                                    }, config.strokeGapMs + 40L)
                                }
                            }, maxOf(220L, config.strokeGapMs + 120L))
                        },
                        onAccepted = {
                            if (isCurrentDrawingRun(onFinished)) {
                                recordFrameExecutionResult(
                                    step.contract,
                                    FlipaClipFrameActionOutcome.DISPATCH_ACCEPTED,
                                    FlipaClipPostDrawVisualVerificationState.NOT_RUN,
                                    "Android accepted the fill tap dispatch; the completion callback is pending."
                                )
                            }
                        },
                        onCancelled = {
                            releaseBeforeImage()
                            if (!isCurrentDrawingRun(onFinished)) return@tapPoint
                            val reason = "Android cancelled the fill tap."
                            recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.GESTURE_CANCELLED,
                                FlipaClipPostDrawVisualVerificationState.NOT_RUN, reason)
                            latestExecutionFailureReason = reason
                            isCancelled = true
                            finishDrawing(onFinished)
                        },
                        onRejected = {
                            releaseBeforeImage()
                            if (!isCurrentDrawingRun(onFinished)) return@tapPoint
                            val reason = "Android rejected the fill tap dispatch."
                            recordFrameExecutionResult(step.contract, FlipaClipFrameActionOutcome.DISPATCH_REJECTED,
                                FlipaClipPostDrawVisualVerificationState.NOT_RUN, reason)
                            latestExecutionFailureReason = reason
                            isCancelled = true
                            finishDrawing(onFinished)
                        }
                    )
                }
            }
            is DrawStep.ClickRole -> {
                if (step.role == FlipaClipControlRole.PASTE && step.requireTimelineChange) {
                    // Pasting modifies the selected cel's artwork, not necessarily the
                    // timeline's accessibility inventory. Verify a canvas write instead.
                    clickRoleAndVerifyCanvasChange(
                        step.role, targets.canvasRect, step.delayAfterMs,
                        isCurrent = { isCurrentDrawingRun(onFinished) }
                    ) { changed ->
                        if (!isCurrentDrawingRun(onFinished)) return@clickRoleAndVerifyCanvasChange
                        if (changed) {
                            executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                        } else {
                            latestExecutionFailureReason =
                                "Paste was dispatched but no visible canvas change was verified. Pixel change alone does not prove intended artwork."
                            isCancelled = true
                            finishDrawing(onFinished)
                        }
                    }
                } else {
                    val before = refreshUiCatalog()
                    val beforeTimeline = FlipaClipTimelineStateMatcher.signature(before)
                    if (!clickLiveRole("Studio", step.role)) {
                        failDrawingStep(
                            "Could not uniquely resolve or activate the FlipaClip " + step.role + " control.",
                            onFinished
                        )
                    } else handler.postDelayed({
                       if (!isCurrentDrawingRun(onFinished)) return@postDelayed
                        val after = refreshUiCatalog()
                        val editorStillStudio = detectCurrentEditorMode() == "Studio"
                        val controlStillUnique = FlipaClipEditorLayoutProfile.forMode("Studio")
                            .resolve(step.role, after) != null
                        val timelineTransitionValid = when (step.role) {
                            FlipaClipControlRole.ADD_FRAME ->
                                FlipaClipTimelineStateMatcher.frameAdded(before, after)
                            FlipaClipControlRole.NEXT_FRAME ->
                                FlipaClipTimelineStateMatcher.selectedFrameChanged(before, after)
                            else -> FlipaClipTimelineStateMatcher.changed(beforeTimeline, after)
                        }
                        if (!editorStillStudio || !controlStillUnique ||
                            (step.requireTimelineChange && !timelineTransitionValid)) {
                            failDrawingStep(
                                "FlipaClip " + step.role + " action was dispatched but its required editor/control/timeline postcondition was not verified.",
                                onFinished
                            )
                        } else {
                            executeStep(steps, index + 1, targets, config, onProgress, onFinished)
                        }
                    }, step.delayAfterMs)
                }
            }
        }
    }

    /**
     * Re-check the actual toolbar selection immediately before every canvas mutation.
     * The cached activeTool value is not sufficient because users or mode changes can
     * alter FlipaClip's toolbar between queued steps.
     */
    private fun verifyDrawingToolSelection(tool: FlipaClipTool): String? =
        FlipaClipDrawingToolGuard.failureReason(
            tool = tool,
            activeTool = activeTool,
            editorMode = detectCurrentEditorMode(),
            snapshot = refreshUiCatalog()
        )

    private fun verifyFrameExecutionTarget(contract: FlipaClipFrameExecutionContract): String? {
        if (!isFreshStudioSession()) return "FlipaClip Studio session could not be verified immediately before drawing."
        val snapshot = refreshUiCatalog()
        return FlipaClipFrameExecutionTargetVerifier.failureReason(contract, snapshot)
    }

    private fun recordFrameExecutionResult(
        contract: FlipaClipFrameExecutionContract,
        outcome: FlipaClipFrameActionOutcome,
        visualVerification: FlipaClipPostDrawVisualVerificationState,
        detail: String?
    ) {
        val updated = latestFrameExecutionResults.filterNot { it.contract.drawingId == contract.drawingId } +
            FlipaClipFrameExecutionResult(contract, outcome, visualVerification, detail)
        latestFrameExecutionResults = updated
    }

    private fun detectEditorMode(snapshot: FlipaClipUiSnapshot): String? {
        if (snapshot.packageName != FLIPACLIP_PACKAGE || snapshot.truncated ||
            !FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)
        ) return null
        val now = System.currentTimeMillis()
        val shotAt = latestScreenshotCapturedAtEpochMs
        val fresh = shotAt != null && now >= shotAt && now - shotAt <= 2_000L
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
        return FlipaClipEditorModeDetector.detect(
            snapshot, if (fresh) latestVisualTextDetections else emptyList(),
            metrics.widthPixels, metrics.heightPixels,
            if (fresh) latestFlipaClipScreenshot?.width ?: 0 else 0,
            if (fresh) latestFlipaClipScreenshot?.height ?: 0 else 0
        )
    }

    private fun detectCurrentEditorMode(): String? =
        detectEditorMode(refreshUiCatalog())

    /**
     * Paste is a canvas mutation, not reliably a timeline mutation. Require a fresh
     * before/after canvas pixel difference and a still-valid Studio snapshot. This
     * confirms a visible write only, never that the pasted artwork was intended.
     */
    private fun clickRoleAndVerifyCanvasChange(
        role: FlipaClipControlRole,
        canvasRect: RectF,
        delayMs: Long,
        isCurrent: () -> Boolean,
        onResult: (Boolean) -> Unit
    ) {
        captureStrokeVerificationImage { beforeImage ->
            fun releaseBefore() {
                beforeImage?.let { if (!it.isRecycled) it.recycle() }
            }
            if (!isCurrent()) {
                releaseBefore()
                return@captureStrokeVerificationImage
            }
            if (beforeImage == null || beforeImage.isRecycled ||
                !clickLiveRole("Studio", role)
            ) {
                releaseBefore()
                onResult(false)
                return@captureStrokeVerificationImage
            }
            handler.postDelayed({
                if (!isCurrent()) {
                    releaseBefore()
                    return@postDelayed
                }
                captureStrokeVerificationImage { afterImage ->
                    if (!isCurrent()) {
                        releaseBefore()
                        afterImage?.let { if (!it.isRecycled) it.recycle() }
                        return@captureStrokeVerificationImage
                    }
                    val visualState = try {
                        verifyVisibleCanvasChange(beforeImage, afterImage, canvasRect)
                    } catch (_: RuntimeException) {
                        FlipaClipPostDrawVisualVerificationState.UNAVAILABLE
                    } finally {
                        releaseBefore()
                        afterImage?.let { if (!it.isRecycled) it.recycle() }
                    }
                    val after = refreshUiCatalog()
                    val studioStillValid = FlipaClipUiSnapshotGuard.isFreshFlipaClip(after) &&
                        detectCurrentEditorMode() == "Studio"
                    onResult(
                        visualState == FlipaClipPostDrawVisualVerificationState.VERIFIED &&
                            studioStillValid
                    )
                }
            }, delayMs.coerceAtLeast(120L))
        }
    }

    /** Clicks only one freshly resolved, enabled accessibility control in the expected mode. */
    private fun clickLiveRole(mode: String, role: FlipaClipControlRole): Boolean {
        if (detectCurrentEditorMode() != mode) return false
        val snapshot = refreshUiCatalog()
        if (snapshot.packageName != FLIPACLIP_PACKAGE || snapshot.truncated) return false
        val descriptor = FlipaClipEditorLayoutProfile.forMode(mode)
            .resolve(role, snapshot)?.descriptor ?: return false
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        return click in descriptor.actionIds && performDetectedAction(descriptor.key, click)
    }

    private fun switchEditorMode(destination: String, isCurrent: () -> Boolean, onResult: (Boolean) -> Unit) {
        if (!isCurrent()) return
        if (destination !in setOf("Classic", "Studio")) { onResult(false); return }
        if (detectCurrentEditorMode() == destination) { onResult(true); return }
        val snapshot = refreshUiCatalog()
        if (snapshot.packageName != FLIPACLIP_PACKAGE || snapshot.truncated) { onResult(false); return }
        val normalized = destination.lowercase()
        val matches = snapshot.controls.filter {
            it.enabled && it.packageName == FLIPACLIP_PACKAGE &&
                it.label.lowercase().filter(Char::isLetterOrDigit) == normalized &&
                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK in it.actionIds
        }
        val selector = matches.singleOrNull()
        if (selector == null || !performDetectedAction(
                selector.key, android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
            )) { onResult(false); return }
        // Wait for FlipaClip's mode transition and a fresh screenshot/OCR observation.
        handler.postDelayed({ if (isCurrent()) onResult(detectCurrentEditorMode() == destination) }, 1_250L)
    }

    /**
     * Creates the requested numbered layer inventory in Classic mode.
     * Premium permits unlimited layers; every addition is still verified from a
     * fresh, contiguous accessibility inventory before the next action.
     */
    private fun ensureLayerCountLive(requiredCount: Int, isCurrent: () -> Boolean, onResult: (Boolean) -> Unit) {
        if (!isCurrent()) return
        if (requiredCount < 1 || detectCurrentEditorMode() != "Classic") {
            onResult(false)
            return
        }

        val profile = FlipaClipEditorLayoutProfile.forMode("Classic")
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK

        fun closePanelAndVerify() {
            if (!isCurrent()) return
            if (!clickLiveRole("Classic", FlipaClipControlRole.LAYER_PANEL)) {
                onResult(false)
                return
            }
            handler.postDelayed({
               if (!isCurrent()) return@postDelayed
                val closed = refreshUiCatalog()
                val panelDismissed = FlipaClipUiSnapshotGuard.isFreshFlipaClip(closed) &&
                    profile.resolve(FlipaClipControlRole.ADD_LAYER, closed) == null &&
                    detectCurrentEditorMode() == "Classic"
                onResult(panelDismissed)
            }, configSafeDelay())
        }

        fun ensureIndex(index: Int) {
            if (!isCurrent()) return
            val snapshot = refreshUiCatalog()
            if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) {
                onResult(false)
                return
            }
            if (FlipaClipLayerRowMatcher.hasContiguousLayers(snapshot, index)) {
                if (index >= requiredCount) closePanelAndVerify() else ensureIndex(index + 1)
                return
            }

            // A gap in the numbered inventory is ambiguous; never create a layer
            // on top of an incomplete or partially visible inventory.
            if (!FlipaClipLayerRowMatcher.hasContiguousLayers(snapshot, index - 1)) {
                onResult(false)
                return
            }
            val addLayer = profile.resolve(FlipaClipControlRole.ADD_LAYER, snapshot)?.descriptor
            if (addLayer == null || click !in addLayer.actionIds ||
                !performDetectedAction(addLayer.key, click)
            ) {
                onResult(false)
                return
            }
            handler.postDelayed({
                if (!isCurrent()) return@postDelayed
val afterAdd = refreshUiCatalog()
                val created = FlipaClipLayerRowMatcher.layerAdded(snapshot, afterAdd, index)
                if (!created) {
                    onResult(false)
                } else if (index >= requiredCount) {
                    closePanelAndVerify()
                } else {
                    ensureIndex(index + 1)
                }
            }, configSafeDelay())
        }

        fun openPanelIfNeeded() {
            if (!isCurrent()) return
            val snapshot = refreshUiCatalog()
            if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(snapshot)) {
                onResult(false)
                return
            }
            if (profile.resolve(FlipaClipControlRole.ADD_LAYER, snapshot) != null) {
                ensureIndex(1)
            } else {
                if (!clickLiveRole("Classic", FlipaClipControlRole.LAYER_PANEL)) {
                    onResult(false)
                    return
                }
                handler.postDelayed({ if (!isCurrent()) return@postDelayed
ensureIndex(1) }, configSafeDelay())
            }
        }

        openPanelIfNeeded()
    }

    /** Applies a numeric Brush setting only inside the verified Brush options panel. */
    private fun setBrushPropertyLive(
        property: FlipaClipBrushPropertyMatcher.Property, requestedValue: Float,
        delayMs: Long, isCurrent: () -> Boolean, onResult: (Boolean) -> Unit
    ) {
        if (!isCurrent()) return
        if (activeTool != FlipaClipTool.BRUSH || detectCurrentEditorMode() != "Studio") { onResult(false); return }
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val baseline = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(baseline)) { onResult(false); return }
        val baselineBrush = profile.resolve(FlipaClipControlRole.BRUSH, baseline)?.descriptor
            ?: run { onResult(false); return }
        val progressAction = 0x01020001
        fun fail() { if (!isCurrent()) return; isCancelled = true; onResult(false) }
        fun applyFromOpenPanel() {
            if (!isCurrent()) return
            val before = refreshUiCatalog()
            val slider = FlipaClipBrushPropertyMatcher.findSlider(before, property)
            val value = slider?.let { FlipaClipBrushPropertyMatcher.validatedValue(it, requestedValue) }
            if (slider == null || value == null || progressAction !in slider.actionIds ||
                !performBrushProgressAction(slider.key, property, value)) { fail(); return }
            handler.postDelayed({
               if (!isCurrent()) return@postDelayed
                val after = refreshUiCatalog()
                if (!FlipaClipBrushPropertyMatcher.hasAppliedValue(before, after, property, value)) {
                    fail(); return@postDelayed
                }
                if (!clickLiveRole("Studio", FlipaClipControlRole.BRUSH)) { fail(); return@postDelayed }
                handler.postDelayed({
                    if (!isCurrent()) return@postDelayed
val closed = refreshUiCatalog()
                    val restored = profile.resolve(FlipaClipControlRole.BRUSH, closed)?.descriptor
                    val sliderGone = FlipaClipBrushPropertyMatcher.findSlider(closed, property) == null
                    val baselineRestored = FlipaClipUiSnapshotGuard.isFreshFlipaClip(closed) && restored != null &&
                        restored.key == baselineBrush.key && restored.bounds == baselineBrush.bounds &&
                        restored.actionIds == baselineBrush.actionIds
                    onResult(sliderGone && baselineRestored && detectCurrentEditorMode() == "Studio")
                }, delayMs)
            }, delayMs)
        }
        // FlipaClip's tool-options workflow is a double tap; close with the same parent.
        if (!clickLiveRole("Studio", FlipaClipControlRole.BRUSH)) { onResult(false); return }
        handler.postDelayed({
            if (!isCurrent()) return@postDelayed
if (!clickLiveRole("Studio", FlipaClipControlRole.BRUSH)) { fail(); return@postDelayed }
            handler.postDelayed({ if (!isCurrent()) return@postDelayed
applyFromOpenPanel() }, delayMs)
        }, 130L)
    }

    /** Lasso is complete only after Transform exposes the exact selection actions. */
    private fun verifyLassoSelectionLive(delayMs: Long, isCurrent: () -> Boolean, onResult: (Boolean) -> Unit) {
        if (!isCurrent()) return
        val failure = verifyDrawingToolSelection(FlipaClipTool.LASSO)
        if (failure != null || !clickLiveRole("Studio", FlipaClipControlRole.TRANSFORM)) {
            latestExecutionFailureReason = failure ?: "Could not switch from Lasso to Transform after selection."
            onResult(false); return
        }
        handler.postDelayed({
            if (!isCurrent()) return@postDelayed
            val after = refreshUiCatalog()
            val verified = detectCurrentEditorMode() == "Studio" &&
                FlipaClipToolSelectionMatcher.isSelected(after, FlipaClipControlRole.TRANSFORM) &&
                FlipaClipLassoSelectionMatcher.hasActiveSelection(after)
            if (verified) activeTool = FlipaClipTool.TRANSFORM
            onResult(verified)
        }, delayMs.coerceAtLeast(180L))
    }

    /**
     * Applies a transform only to an existing selection exposed by FlipaClip.
     * A fresh selected Transform tool and one exact action node are required.
     * Before/after screenshots must prove a visible canvas write; this is not a
     * semantic correctness check. No coordinate-based move/drag is attempted.
     */
    private fun applyTransformActionLive(
        action: FlipaClipTransformAction,
        canvasRect: RectF,
        delayMs: Long,
        isCurrent: () -> Boolean,
        onResult: (Boolean) -> Unit
    ) {
        if (!isCurrent()) return
        if (activeTool != FlipaClipTool.TRANSFORM || detectCurrentEditorMode() != "Studio") {
            onResult(false)
            return
        }
        val baseline = refreshUiCatalog()
        // A visible Transform toolbar alone is not proof of a live selection.
        // Require the complete, exact selection-action set before any destructive
        // or modifying command is allowed to run.
        if (!FlipaClipLassoSelectionMatcher.hasActiveSelection(baseline)) {
            onResult(false)
            return
        }
        val target = FlipaClipTransformActionMatcher.findAction(baseline, action)
            ?: run { onResult(false); return }
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK

        captureStrokeVerificationImage { beforeImage ->
            if (!isCurrent()) { beforeImage?.let { if (!it.isRecycled) it.recycle() }; return@captureStrokeVerificationImage }
            if (beforeImage == null || beforeImage.isRecycled) {
                onResult(false)
                return@captureStrokeVerificationImage
            }
            fun releaseBefore() {
                if (!beforeImage.isRecycled) beforeImage.recycle()
            }
            val overlayBefore = recognizeTransformOverlay(beforeImage, canvasRect)
            if (overlayBefore == null) {
                releaseBefore()
                onResult(false)
                return@captureStrokeVerificationImage
            }
            val current = refreshUiCatalog()
            val live = FlipaClipTransformActionMatcher.findAction(current, action)
            if (live == null || live.key != target.key || live.bounds != target.bounds ||
                click !in live.actionIds || !performDetectedAction(live.key, click)
            ) {
                releaseBefore()
                onResult(false)
                return@captureStrokeVerificationImage
            }
            handler.postDelayed({
                if (!isCurrent()) { releaseBefore(); return@postDelayed }
                captureStrokeVerificationImage { afterImage ->
                    if (!isCurrent()) { releaseBefore(); afterImage?.let { if (!it.isRecycled) it.recycle() }; return@captureStrokeVerificationImage }
                    val overlayAfter = if (action == FlipaClipTransformAction.DELETE_SELECTION) null
                        else afterImage?.let { recognizeTransformOverlay(it, canvasRect) }
                    val verification = try {
                        verifyVisibleCanvasChange(beforeImage, afterImage, canvasRect)
                    } catch (_: RuntimeException) {
                        FlipaClipPostDrawVisualVerificationState.UNAVAILABLE
                    } finally {
                        releaseBefore()
                        afterImage?.let { if (!it.isRecycled) it.recycle() }
                    }
                    val afterSnapshot = refreshUiCatalog()
                    val transformStillSelected =
                        FlipaClipToolSelectionMatcher.isSelected(
                            afterSnapshot, FlipaClipControlRole.TRANSFORM
                        )
                    // Flip operations must leave the selected artwork selected.
                    // Delete is allowed to clear it, so only its visible canvas write
                    // and continued Transform mode are required after dispatch.
                    val selectionStillActive = action == FlipaClipTransformAction.DELETE_SELECTION ||
                        (FlipaClipTransformGestureGuard.isReady(afterSnapshot) && overlayAfter != null)
                    onResult(
                        verification == FlipaClipPostDrawVisualVerificationState.VERIFIED &&
                            detectCurrentEditorMode() == "Studio" &&
                            transformStillSelected && selectionStillActive
                    )
                }
            }, delayMs.coerceAtLeast(180L))
        }
    }


    /**
     * Performs one guarded native lasso move, resize, or rotate gesture.
     * All gesture points are derived from the recognized live selection overlay and
     * explicitly mapped from the current screenshot bitmap into real display pixels.
     * Success requires the expected selection geometry and a visible canvas change.
     */
    fun transformSelectionWithGesture(
        request: FlipaClipTransformGestureRequest,
        delayMs: Long = 220L,
        onResult: (Boolean) -> Unit
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || isDrawingActive ||
            detectCurrentEditorMode() != "Studio"
        ) return false
        val baseline = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(baseline) ||
            !FlipaClipTransformGestureGuard.isReady(baseline) ||
            !FlipaClipToolSelectionMatcher.isSelected(
                baseline, FlipaClipControlRole.TRANSFORM, "Studio"
            )
        ) return false
        captureStrokeVerificationImage { beforeImage ->
            if (beforeImage == null || beforeImage.isRecycled) {
                beforeImage?.let { if (!it.isRecycled) it.recycle() }
                onResult(false)
                return@captureStrokeVerificationImage
            }
            fun release(bitmap: Bitmap?) {
                bitmap?.let { if (!it.isRecycled) it.recycle() }
            }
            fun fail(after: Bitmap? = null) {
                release(beforeImage)
                release(after)
                onResult(false)
            }
            if (isDrawingActive || detectCurrentEditorMode() != "Studio") {
                fail()
                return@captureStrokeVerificationImage
            }
            val beforeSnapshot = refreshUiCatalog()
            val canvasRect = detectCanvasRectFromScreenshot(beforeImage)
            val overlay = canvasRect?.let { recognizeTransformOverlay(beforeImage, it) }
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
            if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(beforeSnapshot) ||
                !FlipaClipTransformGestureGuard.isReady(beforeSnapshot) ||
                !FlipaClipToolSelectionMatcher.isSelected(
                    beforeSnapshot, FlipaClipControlRole.TRANSFORM, "Studio"
                ) ||
                canvasRect == null || overlay == null || metrics.widthPixels <= 0 || metrics.heightPixels <= 0
            ) {
                fail()
                return@captureStrokeVerificationImage
            }
            val plan = FlipaClipTransformGesturePlanner.create(
                overlay = overlay,
                bitmapWidth = beforeImage.width,
                bitmapHeight = beforeImage.height,
                displayWidth = metrics.widthPixels,
                displayHeight = metrics.heightPixels,
                request = request
            )
            if (plan == null) {
                fail()
                return@captureStrokeVerificationImage
            }
            val latest = refreshUiCatalog()
            if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(latest) ||
                !FlipaClipTransformGestureGuard.isReady(latest) ||
                !FlipaClipToolSelectionMatcher.isSelected(
                    latest, FlipaClipControlRole.TRANSFORM, "Studio"
                ) ||
                detectCurrentEditorMode() != "Studio"
            ) {
                fail()
                return@captureStrokeVerificationImage
            }
            val path = Path().apply {
                moveTo(plan.startX.toFloat(), plan.startY.toFloat())
                lineTo(plan.endX.toFloat(), plan.endY.toFloat())
            }
            val stroke = try {
                GestureDescription.StrokeDescription(path, 0L, 420L)
            } catch (_: IllegalArgumentException) {
                fail()
                return@captureStrokeVerificationImage
            }
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            val accepted = try {
                dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        handler.postDelayed({
                            if (isDrawingActive || detectCurrentEditorMode() != "Studio") {
                                fail()
                                return@postDelayed
                            }
                            captureStrokeVerificationImage { afterImage ->
                                if (afterImage == null || afterImage.isRecycled) {
                                    fail(afterImage)
                                    return@captureStrokeVerificationImage
                                }
                                val afterCanvasRect = detectCanvasRectFromScreenshot(afterImage)
                                val afterOverlay = afterCanvasRect?.let {
                                    recognizeTransformOverlay(afterImage, it)
                                }
                                val visibleChange = try {
                                    verifyVisibleCanvasChange(beforeImage, afterImage, canvasRect) ==
                                        FlipaClipPostDrawVisualVerificationState.VERIFIED
                                } catch (_: RuntimeException) { false }
                                val afterSnapshot = refreshUiCatalog()
                                val verified = afterOverlay != null &&
                                    FlipaClipTransformGesturePlanner.transition(plan, afterOverlay) &&
                                    visibleChange &&
                                    FlipaClipUiSnapshotGuard.isFreshFlipaClip(afterSnapshot) &&
                                    FlipaClipTransformGestureGuard.isReady(afterSnapshot) &&
                                    FlipaClipToolSelectionMatcher.isSelected(
                                        afterSnapshot, FlipaClipControlRole.TRANSFORM
                                    ) && detectCurrentEditorMode() == "Studio"
                                release(beforeImage)
                                release(afterImage)
                                onResult(verified)
                            }
                        }, delayMs.coerceAtLeast(180L))
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        fail()
                    }
                }, null)
            } catch (_: RuntimeException) { false }
            if (!accepted) fail()
        }
        return true
    }

    /**
     * Converts the live canvas bounds into the screenshot's pixel space and requires
     * FlipaClip's pink lasso rectangle plus both floating selection controls.
     */
    private fun recognizeTransformOverlay(bitmap: Bitmap, canvasRect: RectF): FlipaClipTransformOverlay? {
        if (bitmap.isRecycled) return null
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
        if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) return null
        val screenshotCanvas = RectF(
            canvasRect.left * bitmap.width / metrics.widthPixels,
            canvasRect.top * bitmap.height / metrics.heightPixels,
            canvasRect.right * bitmap.width / metrics.widthPixels,
            canvasRect.bottom * bitmap.height / metrics.heightPixels
        )
        return FlipaClipTransformOverlayRecognizer.recognize(bitmap, screenshotCanvas)
    }

    /** Applies a numeric Bucket threshold only when FlipaClip exposes a real 0..100 slider. */
    private fun setBucketThresholdLive(
        requestedPercent: Float,
        delayMs: Long,
        isCurrent: () -> Boolean,
        onResult: (Boolean) -> Unit
    ) {
        if (!isCurrent()) return
        if (activeTool != FlipaClipTool.BUCKET || !requestedPercent.isFinite() ||
            requestedPercent !in 0f..100f || detectCurrentEditorMode() != "Studio"
        ) { onResult(false); return }
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val baseline = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(baseline)) { onResult(false); return }
        val baselineBucket = profile.resolve(FlipaClipControlRole.FILL, baseline)?.descriptor
            ?: run { onResult(false); return }
        fun fail() { if (!isCurrent()) return; isCancelled = true; onResult(false) }

        fun applyFromOpenPanel() {
            if (!isCurrent()) return
            val before = refreshUiCatalog()
            val slider = FlipaClipBucketThresholdMatcher.findNumericSlider(before)
            val value = slider?.let { FlipaClipBucketThresholdMatcher.validatedPercent(it, requestedPercent) }
            if (slider == null || value == null ||
                !performBucketThresholdProgressAction(slider.key, value)
            ) { fail(); return }
            handler.postDelayed({
               if (!isCurrent()) return@postDelayed
                val after = refreshUiCatalog()
                if (!FlipaClipBucketThresholdMatcher.hasAppliedPercent(before, after, requestedPercent)) {
                    fail(); return@postDelayed
                }
                if (!clickLiveRole("Studio", FlipaClipControlRole.FILL)) { fail(); return@postDelayed }
                handler.postDelayed({
                    if (!isCurrent()) return@postDelayed
val closed = refreshUiCatalog()
                    val restored = profile.resolve(FlipaClipControlRole.FILL, closed)?.descriptor
                    val sliderGone = FlipaClipBucketThresholdMatcher.findNumericSlider(closed) == null
                    val baselineRestored = FlipaClipUiSnapshotGuard.isFreshFlipaClip(closed) &&
                        restored != null && restored.key == baselineBucket.key &&
                        restored.bounds == baselineBucket.bounds && restored.actionIds == baselineBucket.actionIds
                    onResult(sliderGone && baselineRestored && detectCurrentEditorMode() == "Studio")
                }, delayMs)
            }, delayMs)
        }

        if (!clickLiveRole("Studio", FlipaClipControlRole.FILL)) { onResult(false); return }
        handler.postDelayed({
            if (!isCurrent()) return@postDelayed
if (!clickLiveRole("Studio", FlipaClipControlRole.FILL)) { fail(); return@postDelayed }
            handler.postDelayed({ if (!isCurrent()) return@postDelayed
applyFromOpenPanel() }, delayMs)
        }, 130L)
    }

    /** Executes ACTION_SET_PROGRESS only on the same freshly re-resolved threshold slider. */
    private fun performBucketThresholdProgressAction(controlKey: String, percent: Float): Boolean {
        val snapshot = refreshUiCatalog()
        val descriptor = FlipaClipBucketThresholdMatcher.findNumericSlider(snapshot) ?: return false
        if (descriptor.key != controlKey ||
            FlipaClipBucketThresholdMatcher.validatedPercent(descriptor, percent) == null
        ) return false
        val args = android.os.Bundle().apply {
            putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, percent)
        }
        return performLiveAccessibilityAction(descriptor, 0x01020001, args)
    }

    /** Re-resolves slider identity, hierarchy and bounds before ACTION_SET_PROGRESS. */
    private fun performBrushProgressAction(
        controlKey: String, property: FlipaClipBrushPropertyMatcher.Property, value: Float
    ): Boolean {
        val snapshot = refreshUiCatalog()
        val descriptor = FlipaClipBrushPropertyMatcher.findSlider(snapshot, property) ?: return false
        if (descriptor.key != controlKey || FlipaClipBrushPropertyMatcher.validatedValue(descriptor, value) == null) return false
        val args = android.os.Bundle().apply {
            putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value)
        }
        return performLiveAccessibilityAction(descriptor, 0x01020001, args)
    }

    /**
     * Changes color only through a verified accessibility sequence:
     * open picker -> observe picker -> select unique named swatch -> verify selection
     * -> observe automatic dismissal or close via the semantic Color control ->
     * verify the original Color and Brush controls have returned.
     */
    private fun selectColorLive(role: ColorRole, delayMs: Long, isCurrent: () -> Boolean, onResult: (Boolean) -> Unit) {
        if (!isCurrent()) return
        if (detectCurrentEditorMode() != "Studio") { onResult(false); return }
        val profile = FlipaClipEditorLayoutProfile.forMode("Studio")
        val baseline = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(baseline) ||
            FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(baseline)
        ) { onResult(false); return }
        val baselineColor = profile.resolve(FlipaClipControlRole.COLOR, baseline)?.descriptor
        val baselineBrush = profile.resolve(FlipaClipControlRole.BRUSH, baseline)?.descriptor
        if (baselineColor == null || baselineBrush == null) { onResult(false); return }

        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        if (click !in baselineColor.actionIds || !performDetectedAction(baselineColor.key, click)) {
            onResult(false); return
        }
        handler.postDelayed({
               if (!isCurrent()) return@postDelayed
            val opened = refreshUiCatalog()
            if (!FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(opened)) {
                onResult(false); return@postDelayed
            }
            val swatch = FlipaClipPaletteColorMatcher.findSwatch(opened, role)
            if (swatch == null || !performDetectedAction(swatch.key, click)) {
                onResult(false); return@postDelayed
            }
            handler.postDelayed({
                if (!isCurrent()) return@postDelayed
val afterSelection = refreshUiCatalog()
                if (!FlipaClipPaletteColorMatcher.isSelected(afterSelection, role)) {
                    onResult(false); return@postDelayed
                }
                if (!FlipaClipColorPickerStateMatcher.hasOpenPickerEvidence(afterSelection)) {
                    onResult(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
                        baseline, afterSelection
                    ))
                    return@postDelayed
                }

                val closeControl = profile.resolve(FlipaClipControlRole.COLOR, afterSelection)?.descriptor
                if (closeControl == null || click !in closeControl.actionIds ||
                    !performDetectedAction(closeControl.key, click)
                ) { onResult(false); return@postDelayed }
                handler.postDelayed({
                    if (!isCurrent()) return@postDelayed
val closed = refreshUiCatalog()
                    onResult(FlipaClipColorPickerTransitionMatcher.hasReturnedToBaseline(
                        baseline, closed
                    ))
                }, delayMs.coerceAtLeast(120L))
            }, 180L)
        }, delayMs.coerceAtLeast(180L))
    }

    /**
     * Renames the uniquely selected layer through FlipaClip's live Rename dialog.
     * Every transition is re-observed; no guessed dialog coordinates or blind taps are used.
     */
    fun renameSelectedLayer(newName: String, onResult: (Boolean) -> Unit): Boolean {
        val requestedName = newName.trim()
        if (isDrawingActive || requestedName.isBlank() || requestedName.length > 32 ||
            requestedName.any { it.isISOControl() }
        ) return false
        val mode = detectCurrentEditorMode() ?: return false
        if (mode !in setOf("Studio", "Classic")) return false
        val before = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before)) return false
        val selectedIndex = FlipaClipLayerRowMatcher.selectedLayerIndex(before) ?: return false
        if (!FlipaClipLayerRowMatcher.hasOnlySelectedLayer(before, selectedIndex)) return false
        val selectedRow = FlipaClipLayerRowMatcher.findLayer(before, selectedIndex) ?: return false
        val rename = FlipaClipEditorLayoutProfile.forMode(mode)
            .resolve(FlipaClipControlRole.LAYER_RENAME, before)?.descriptor ?: return false
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        if (click !in rename.actionIds || !performDetectedAction(rename.key, click)) return false

        handler.postDelayed({
            if (detectCurrentEditorMode() != mode) {
                onResult(false)
                return@postDelayed
            }
            val dialog = refreshUiCatalog()
            val input = FlipaClipLayerRenameMatcher.nameInput(dialog) ?: run {
                onResult(false)
                return@postDelayed
            }
            val setText = android.view.accessibility.AccessibilityNodeInfo.ACTION_SET_TEXT
            val args = android.os.Bundle().apply {
                putCharSequence(
                    android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    requestedName
                )
            }
            if (!performLiveAccessibilityAction(input, setText, args)) {
                onResult(false)
                return@postDelayed
            }
            handler.postDelayed({
                val typed = refreshUiCatalog()
                if (!FlipaClipLayerRenameMatcher.inputContainsName(typed, requestedName)) {
                    onResult(false)
                    return@postDelayed
                }
                val confirm = FlipaClipLayerRenameMatcher.confirmButton(typed) ?: run {
                    onResult(false)
                    return@postDelayed
                }
                if (!performDetectedAction(confirm.key, click)) {
                    onResult(false)
                    return@postDelayed
                }
                handler.postDelayed({
                    val after = refreshUiCatalog()
                    onResult(
                        detectCurrentEditorMode() == mode &&
                            FlipaClipLayerRenameMatcher.renamedSelectedLayerTransition(
                                before, after, selectedRow, requestedName
                            )
                    )
                }, configSafeDelay())
            }, 180L)
        }, configSafeDelay())
        return true
    }

    /**
     * Toggles one selected-layer property only when the live state is known.
     * The selected numbered layer must remain unchanged after the mutation.
     */
    fun toggleSelectedLayerProperty(
        role: FlipaClipControlRole,
        onResult: (Boolean) -> Unit
    ): Boolean {
        if (role !in setOf(
                FlipaClipControlRole.LAYER_LOCK,
                FlipaClipControlRole.LAYER_VISIBILITY,
                FlipaClipControlRole.GUIDE_LAYER,
                FlipaClipControlRole.ALPHA_LOCK,
                FlipaClipControlRole.CLIPPING_MASK
            )
        ) return false
        val mode = detectCurrentEditorMode() ?: return false
        if (mode !in setOf("Studio", "Classic")) return false
        val before = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before)) return false
        val selectedLayer = FlipaClipLayerRowMatcher.selectedLayerIndex(before) ?: return false
        val control = FlipaClipLayerPropertyActionMatcher.toggleControl(before, role) ?: return false
        val desired = if (control.checked) FlipaClipLayerToggleState.OFF else FlipaClipLayerToggleState.ON
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        if (click !in control.actionIds || !performDetectedAction(control.key, click)) return false
        handler.postDelayed({
            val after = refreshUiCatalog()
            val verified = FlipaClipLayerPropertyActionMatcher.toggleState(after, role) == desired &&
                FlipaClipLayerRowMatcher.selectedLayerIndex(after) == selectedLayer &&
                detectCurrentEditorMode() == mode
            onResult(verified)
        }, configSafeDelay())
        return true
    }

    /** Sets selected-layer opacity through the live numeric range control only. */
    fun setSelectedLayerOpacity(percent: Float, onResult: (Boolean) -> Unit): Boolean {
        if (!percent.isFinite() || percent !in 0f..100f) return false
        val mode = detectCurrentEditorMode() ?: return false
        if (mode !in setOf("Studio", "Classic")) return false
        val before = refreshUiCatalog()
        if (!FlipaClipUiSnapshotGuard.isFreshFlipaClip(before)) return false
        val selectedLayer = FlipaClipLayerRowMatcher.selectedLayerIndex(before) ?: return false
        val control = FlipaClipLayerPropertyActionMatcher.opacityControl(before) ?: return false
        val target = FlipaClipLayerPropertyActionMatcher.opacityProgressValue(before, percent) ?: return false
        val args = android.os.Bundle().apply {
            putFloat(android.view.accessibility.AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, target)
        }
        if (!performLiveAccessibilityAction(
                control,
                FlipaClipLayerPropertyActionMatcher.ACTION_SET_PROGRESS,
                args
            )
        ) return false
        handler.postDelayed({
            val after = refreshUiCatalog()
            val verified = FlipaClipLayerPropertyActionMatcher.opacityMatches(after, percent) &&
                FlipaClipLayerRowMatcher.selectedLayerIndex(after) == selectedLayer &&
                detectCurrentEditorMode() == mode
            onResult(verified)
        }, configSafeDelay())
        return true
    }

    private fun selectStudioLayerLive(layerIndex: Int, isCurrent: () -> Boolean, onResult: (Boolean) -> Unit) {
        if (!isCurrent()) return
        if (detectCurrentEditorMode() != "Studio") { onResult(false); return }
        val snapshot = refreshUiCatalog()
        if (snapshot.packageName != FLIPACLIP_PACKAGE || snapshot.truncated) { onResult(false); return }
        val row = FlipaClipLayerRowMatcher.findLayer(snapshot, layerIndex)
        if (row == null) { onResult(false); return }
        if (FlipaClipLayerRowMatcher.hasOnlySelectedLayer(snapshot, layerIndex)) { onResult(true); return }
        val click = android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK
        if (click !in row.actionIds || !performDetectedAction(row.key, click)) { onResult(false); return }
        handler.postDelayed({
            if (!isCurrent()) return@postDelayed
            val after = refreshUiCatalog()
            val selected = FlipaClipLayerRowMatcher.hasOnlySelectedLayer(after, layerIndex) &&
                detectCurrentEditorMode() == "Studio"
            onResult(selected)
        }, configSafeDelay())
    }

    private fun configSafeDelay(): Long = 420L

    private fun isFreshStudioSession(): Boolean {
        val snapshot = refreshUiCatalog()
        if (snapshot.packageName != FLIPACLIP_PACKAGE || snapshot.truncated) return false
        val now = System.currentTimeMillis()
        val shotAt = latestScreenshotCapturedAtEpochMs
        val fresh = shotAt != null && now >= shotAt && now - shotAt <= 2_000L
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.getRealMetrics(metrics)
        return FlipaClipEditorModeDetector.detect(
            snapshot, if (fresh) latestVisualTextDetections else emptyList(),
            metrics.widthPixels, metrics.heightPixels,
            if (fresh) latestFlipaClipScreenshot?.width ?: 0 else 0,
            if (fresh) latestFlipaClipScreenshot?.height ?: 0 else 0
        ) == "Studio"
    }

    private fun tapPoint(
        point: PointF,
        isCurrent: () -> Boolean,
        onDone: () -> Unit,
        onAccepted: () -> Unit = {},
        onCancelled: () -> Unit,
        onRejected: () -> Unit
    ) {
        val path = Path().apply { moveTo(point.x, point.y) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, 55L)).build()
        val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                if (isCurrent()) onDone()
            }
            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (isCurrent()) onCancelled()
            }
        }, null)
        if (accepted && isCurrent()) onAccepted()
        else if (!accepted && isCurrent()) onRejected()
    }

    private fun mapPoint(norm: PointF, rect: RectF): PointF = PointF(
        rect.left + norm.x.coerceIn(0f, 1f) * rect.width(),
        rect.top + norm.y.coerceIn(0f, 1f) * rect.height()
    )
}

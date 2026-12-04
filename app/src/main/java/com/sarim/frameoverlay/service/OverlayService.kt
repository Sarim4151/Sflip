package com.sarim.frameoverlay.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.sarim.frameoverlay.model.FlipaClipUiTargets
import com.sarim.frameoverlay.parser.FrameLoader
import kotlin.math.roundToInt

class OverlayService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    companion object {
        private const val CHANNEL_ID = "frame_overlay_channel"
        private const val NOTIFICATION_ID = 101
        private const val PREFS_NAME = "flipaclip_calibration_prefs"
        @Volatile var isRunning: Boolean = false
            private set
    }

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateRegistryController.savedStateRegistry

    private lateinit var windowManager: WindowManager
    private lateinit var panelView: ComposeView
    private lateinit var panelParams: WindowManager.LayoutParams
    private lateinit var guideView: ComposeView
    private lateinit var guideParams: WindowManager.LayoutParams

    private var isCalibrating by mutableStateOf(false)
    private var canvasBoundsCalibrated by mutableStateOf(false)
    private var isDrawing by mutableStateOf(false)
    private var isPaused by mutableStateOf(false)
    private var currentFrame by mutableIntStateOf(0)
    private var totalFrames by mutableIntStateOf(0)
    private var statusTag by mutableStateOf("")
    private var isExpanded by mutableStateOf(false)
    private var rangeStartText by mutableStateOf("")
    private var rangeEndText by mutableStateOf("")
    private var rangeStatus by mutableStateOf("Select a boundary frame in FlipaClip Studio first.")
    private var exposureTargetFrameText by mutableStateOf("")
    private var exposureStatus by mutableStateOf("Select one cel in Studio and enter a later target frame.")
    private var duplicateFrameStatus by mutableStateOf("Calibrate the canvas bounds once, then select the final frame in Studio to duplicate and visually verify it.")
    private var isSelectingRange by mutableStateOf(false)
    private var rangeRequestToken by mutableIntStateOf(0)
    private var layerRenameText by mutableStateOf("")
    private var layerOpacityPercent by mutableFloatStateOf(100f)
    private var layerActionStatus by mutableStateOf("Select one numbered layer and open its properties in FlipaClip first.")
    private var isLayerActionPending by mutableStateOf(false)
    private var timelineActionStatus by mutableStateOf("Select a contiguous frame range in FlipaClip to group, ungroup, or split it.")
    private var isTimelineActionPending by mutableStateOf(false)

    private lateinit var baseTargets: FlipaClipUiTargets
    private var boxLeft by mutableFloatStateOf(0f)
    private var boxTop by mutableFloatStateOf(0f)
    private var boxWidth by mutableFloatStateOf(0f)
    private var boxHeight by mutableFloatStateOf(0f)
    private var nextBtnX by mutableFloatStateOf(0f)
    private var nextBtnY by mutableFloatStateOf(0f)
    private var brushX by mutableFloatStateOf(0f)
    private var brushY by mutableFloatStateOf(0f)
    private var bucketX by mutableFloatStateOf(0f)
    private var bucketY by mutableFloatStateOf(0f)
    private var copyX by mutableFloatStateOf(0f)
    private var copyY by mutableFloatStateOf(0f)
    private var pasteX by mutableFloatStateOf(0f)
    private var pasteY by mutableFloatStateOf(0f)
    private var layerX by mutableFloatStateOf(0f)
    private var layerY by mutableFloatStateOf(0f)

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        initScreenTargets()
        startAsForeground()
        attachGuideOverlay()
        attachControlPanel()
    }

    @Suppress("DEPRECATION")
    private fun initScreenTargets() {
        val metrics = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(metrics)
        baseTargets = FlipaClipUiTargets.defaultForScreen(metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat())
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        canvasBoundsCalibrated = prefs.getBoolean("canvasBoundsCalibrated", false)
        boxLeft = prefs.getFloat("boxLeft", baseTargets.canvasRect.left)
        boxTop = prefs.getFloat("boxTop", baseTargets.canvasRect.top)
        boxWidth = prefs.getFloat("boxWidth", baseTargets.canvasRect.width())
        boxHeight = prefs.getFloat("boxHeight", baseTargets.canvasRect.height())
        nextBtnX = prefs.getFloat("nextBtnX", baseTargets.nextFramePlus.x)
        nextBtnY = prefs.getFloat("nextBtnY", baseTargets.nextFramePlus.y)
        brushX = prefs.getFloat("brushX", baseTargets.brushTool.x)
        brushY = prefs.getFloat("brushY", baseTargets.brushTool.y)
        bucketX = prefs.getFloat("bucketX", baseTargets.bucketTool.x)
        bucketY = prefs.getFloat("bucketY", baseTargets.bucketTool.y)
        copyX = prefs.getFloat("copyX", baseTargets.copyButton.x)
        copyY = prefs.getFloat("copyY", baseTargets.copyButton.y)
        pasteX = prefs.getFloat("pasteX", baseTargets.pasteButton.x)
        pasteY = prefs.getFloat("pasteY", baseTargets.pasteButton.y)
        layerX = prefs.getFloat("layerX", baseTargets.layerButton.x)
        layerY = prefs.getFloat("layerY", baseTargets.layerButton.y)
    }

    private fun saveCalibration(markCanvasBoundsCalibrated: Boolean = false) {
        val editor = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
            .putFloat("boxLeft", boxLeft).putFloat("boxTop", boxTop)
            .putFloat("boxWidth", boxWidth).putFloat("boxHeight", boxHeight)
            .putFloat("nextBtnX", nextBtnX).putFloat("nextBtnY", nextBtnY)
            .putFloat("brushX", brushX).putFloat("brushY", brushY)
            .putFloat("bucketX", bucketX).putFloat("bucketY", bucketY)
            .putFloat("copyX", copyX).putFloat("copyY", copyY)
            .putFloat("pasteX", pasteX).putFloat("pasteY", pasteY)
            .putFloat("layerX", layerX).putFloat("layerY", layerY)
        // Only an explicit exit from calibration mode may unlock screenshot-based
        // artwork verification. Service teardown merely persists the last values.
        if (markCanvasBoundsCalibrated) {
            canvasBoundsCalibrated = true
            editor.putBoolean("canvasBoundsCalibrated", true)
        }
        editor.apply()
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Frame Overlay Service", NotificationManager.IMPORTANCE_LOW))
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("FrameOverlayDrawer Active")
            .setContentText("Ready to draw on FlipaClip")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun attachGuideOverlay() {
        guideParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        guideView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@OverlayService); setViewTreeSavedStateRegistryOwner(this@OverlayService)
            setContent { CalibrationOverlay() }
        }
        windowManager.addView(guideView, guideParams)
    }

    private fun attachControlPanel() {
        panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 120; y = 48 }
        panelView = ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@OverlayService); setViewTreeSavedStateRegistryOwner(this@OverlayService)
            setContent { FloatingControlBar() }
        }
        windowManager.addView(panelView, panelParams)
    }

    private fun setGuidePassthrough(passthrough: Boolean) {
        guideParams.flags = if (passthrough) guideParams.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE else guideParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        windowManager.updateViewLayout(guideView, guideParams)
    }

    private fun toggleDrawing() {
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            Toast.makeText(this, "Enable FrameOverlay Auto-Drawer in Accessibility Settings first", Toast.LENGTH_LONG).show(); return
        }
        if (isDrawing) {
            service.cancelDrawing()
            isDrawing = false
            isPaused = false
            statusTag = ""
            return
        }
        if (isCalibrating) { saveCalibration(markCanvasBoundsCalibrated = true); isCalibrating = false; setGuidePassthrough(true) }
        isDrawing = true
        isPaused = false

        val project = FrameLoader.currentProject
        val updatedTargets = baseTargets.copy(
            canvasRect = RectF(boxLeft, boxTop, boxLeft + boxWidth, boxTop + boxHeight),
            nextFramePlus = PointF(nextBtnX, nextBtnY),
            brushTool = PointF(brushX, brushY),
            bucketTool = PointF(bucketX, bucketY),
            copyButton = PointF(copyX, copyY),
            pasteButton = PointF(pasteX, pasteY),
            layerButton = PointF(layerX, layerY)
        )
        service.drawFrames(
            frames = project.frames, targets = updatedTargets, config = FrameLoader.drawConfig,
            onProgress = { idx, total, sceneTitle, phase -> currentFrame = idx + 1; totalFrames = total; statusTag = phase },
            onFinished = {
                isDrawing = false
                isPaused = false
                val results = AutoDrawAccessibilityService.latestFrameExecutionResults
                val completed = results.count { it.actionOutcome == FlipaClipFrameActionOutcome.GESTURE_COMPLETED }
                val unverified = results.count {
                    it.postDrawVisualVerificationState == FlipaClipPostDrawVisualVerificationState.NOT_IMPLEMENTED
                }
                val failure = AutoDrawAccessibilityService.latestExecutionFailureReason
                statusTag = when {
                    failure != null && completed > 0 -> "Stopped after " + completed + ": " + failure.take(56)
                    failure != null -> "Blocked: " + failure.take(72)
                    completed > 0 -> "Sent " + completed + " gestures; " + unverified + " need visual review"
                    else -> "No drawing actions completed"
                }
            }
        )
    }

    private fun setPanelFocusable(focusable: Boolean) {
        if (!::panelParams.isInitialized || !::panelView.isInitialized) return
        panelParams.flags = if (focusable) {
            (panelParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()) or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            (panelParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) and
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL.inv()
        }
        runCatching { windowManager.updateViewLayout(panelView, panelParams) }
    }

    private fun extendSelectedCelExposureFromOverlay() {
        if (isDrawing || isSelectingRange || isTimelineActionPending || isLayerActionPending) return
        val targetFrame = exposureTargetFrameText.toIntOrNull()
        if (targetFrame == null || targetFrame <= 0) {
            exposureStatus = "Enter a positive target frame number."
            return
        }
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            exposureStatus = "Blocked: enable Sflip accessibility service."
            return
        }
        isTimelineActionPending = true
        exposureStatus = "Checking the selected cel and visible target frame…"
        val accepted = service.extendSelectedCelExposureToFrame(targetFrame) { verified ->
            isTimelineActionPending = false
            exposureStatus = if (verified) {
                "Verified: selected cel exposure reaches frame $targetFrame."
            } else {
                "Not verified: the selected cel's exposure span did not match. Inspect the Studio timeline."
            }
        }
        if (!accepted) {
            isTimelineActionPending = false
            exposureStatus = "Blocked: select one cel in Studio and ensure the later target frame is visible."
        }
    }

    private fun duplicateSelectedLastFrameFromOverlay() {
        if (isDrawing || isSelectingRange || isTimelineActionPending || isLayerActionPending) return
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            duplicateFrameStatus = "Blocked: enable Sflip accessibility service."
            return
        }
        isTimelineActionPending = true
        duplicateFrameStatus = "Opening the selected frame's native Copy menu…"
        val accepted = service.duplicateSelectedLastFrame { appended ->
            isTimelineActionPending = false
            duplicateFrameStatus = if (appended) {
                "Frame appended and selected. Accessibility confirms the new frame; inspect its artwork visually."
            } else {
                "Not verified. No success was reported; inspect the Studio timeline before retrying."
            }
        }
        if (!accepted) {
            isTimelineActionPending = false
            duplicateFrameStatus = "Blocked: select the unique final frame and one layer in Studio."
        }
    }

    private fun selectFrameRangeFromOverlay() {
        if (isSelectingRange || isDrawing) return
        val start = rangeStartText.toIntOrNull()
        val end = rangeEndText.toIntOrNull()
        if (start == null || end == null || start <= 0 || end <= start) {
            rangeStatus = "Enter positive frame numbers; End must be greater than Start."
            return
        }
        panelView.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(panelView.windowToken, 0)
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            rangeStatus = "Enable Sflip accessibility service before selecting frames."
            return
        }
        rangeRequestToken += 1
        val token = rangeRequestToken
        isSelectingRange = true
        rangeStatus = "Checking the live Studio timeline…"
        val accepted = service.selectFrameRange(start, end) { selected ->
            if (token == rangeRequestToken) {
                isSelectingRange = false
                rangeStatus = if (selected) "Verified: requested frame range selected."
                    else "Not verified. Check the timeline and selected boundary frame."
            }
        }
        if (!accepted) {
            isSelectingRange = false
            rangeStatus = "Could not start. Confirm Studio mode and select Start or End first."
            return
        }
        panelView.postDelayed({
            if (isSelectingRange && rangeRequestToken == token) {
                rangeRequestToken += 1
                isSelectingRange = false
                rangeStatus = "No confirmation within 8 seconds. Inspect the timeline before retrying."
            }
        }, 8_000L)
    }

    private fun renameSelectedLayerFromOverlay() {
        if (isDrawing || isSelectingRange || isLayerActionPending) return
        val requestedName = layerRenameText.trim()
        if (requestedName.isBlank()) {
            layerActionStatus = "Enter a non-empty layer name."
            return
        }
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            layerActionStatus = "Blocked: enable Sflip accessibility service."
            return
        }
        isLayerActionPending = true
        layerActionStatus = "Renaming the uniquely selected FlipaClip layer…"
        val accepted = service.renameSelectedLayer(requestedName) { verified ->
            isLayerActionPending = false
            layerActionStatus = if (verified) {
                layerRenameText = ""
                "Verified: selected layer renamed to $requestedName."
            } else {
                "Not verified: layer rename did not pass the live postcondition. Inspect FlipaClip."
            }
        }
        if (!accepted) {
            isLayerActionPending = false
            layerActionStatus = "Blocked: select exactly one numbered layer and expose its Rename action."
        }
    }

    private fun runLayerToggle(role: FlipaClipControlRole, label: String) {
        if (isDrawing || isSelectingRange || isLayerActionPending) return
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            layerActionStatus = "Blocked: enable Sflip accessibility service."
            return
        }
        isLayerActionPending = true
        layerActionStatus = "Checking the selected layer before changing $label…"
        val accepted = service.toggleSelectedLayerProperty(role) { verified ->
            isLayerActionPending = false
            layerActionStatus = if (verified) "Verified: $label updated on the same selected layer."
                else "Not verified: $label was not confirmed. Inspect FlipaClip before retrying."
        }
        if (!accepted) {
            isLayerActionPending = false
            layerActionStatus = "Blocked: select exactly one numbered layer and open its live properties."
        }
    }

    private fun applyLayerOpacity() {
        if (isDrawing || isSelectingRange || isLayerActionPending) return
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            layerActionStatus = "Blocked: enable Sflip accessibility service."
            return
        }
        isLayerActionPending = true
        layerActionStatus = "Applying " + layerOpacityPercent.toInt() + "% opacity to the selected layer…"
        val requestedPercent = layerOpacityPercent
        val accepted = service.setSelectedLayerOpacity(requestedPercent) { verified ->
            isLayerActionPending = false
            layerActionStatus = if (verified) "Verified: opacity set to " + requestedPercent.toInt() + "%."
                else "Not verified: opacity change was not confirmed. Inspect FlipaClip."
        }
        if (!accepted) {
            isLayerActionPending = false
            layerActionStatus = "Blocked: open the selected layer's live Opacity slider and keep one numbered layer selected."
        }
    }

    private fun runSelectedRangeAction(role: FlipaClipControlRole, label: String) {
        if (isDrawing || isSelectingRange || isTimelineActionPending || isLayerActionPending) return
        val service = AutoDrawAccessibilityService.instance
        if (service == null) {
            timelineActionStatus = "Blocked: enable Sflip accessibility service."
            return
        }
        isTimelineActionPending = true
        timelineActionStatus = "Checking the selected frame range before $label…"
        val accepted = service.performSelectedFrameRangeAction(role) { verified ->
            isTimelineActionPending = false
            timelineActionStatus = if (verified) "Verified: $label changed the selected timeline range."
                else "Not verified: the selected range or timeline state did not match the required postcondition."
        }
        if (!accepted) {
            isTimelineActionPending = false
            timelineActionStatus = "Blocked: select one contiguous range of at least two frames and open its timeline action menu in Studio."
        }
    }

    private fun togglePauseResume() {
        val service = AutoDrawAccessibilityService.instance ?: return
        if (!isDrawing) return
        if (isPaused) {
            if (service.resumeDrawing()) {
                isPaused = false
                statusTag = "Continuing"
            }
        } else if (service.pauseDrawing()) {
            isPaused = true
            statusTag = "Paused"
        }
    }

    @Composable
    private fun FloatingControlBar() {
        MaterialTheme {
            Surface(
                shape = RoundedCornerShape(24.dp), color = Color(0xEA181C24), tonalElevation = 6.dp,
                modifier = Modifier.pointerInput(Unit) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        panelParams.x += dragAmount.x.roundToInt(); panelParams.y += dragAmount.y.roundToInt()
                        windowManager.updateViewLayout(panelView, panelParams)
                    }
                }
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = { toggleDrawing() }) {
                            Icon(if (isDrawing) Icons.Default.Stop else Icons.Default.PlayArrow, null, tint = if (isDrawing) Color(0xFFFF6B6B) else Color(0xFF4ADE80))
                        }
                        if (isDrawing) {
                            IconButton(onClick = { togglePauseResume() }) {
                                Icon(
                                    if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    if (isPaused) "Continue drawing" else "Pause drawing",
                                    tint = if (isPaused) Color(0xFF4ADE80) else Color(0xFFFBBF24)
                                )
                            }
                        }
                        IconButton(onClick = {
                            if (!isDrawing) { if (isCalibrating) saveCalibration(markCanvasBoundsCalibrated = true); isCalibrating = !isCalibrating; setGuidePassthrough(!isCalibrating) }
                        }) {
                            Icon(Icons.Default.CropFree, null, tint = if (isCalibrating) Color(0xFF60A5FA) else Color.White)
                        }
                        Text(if (isDrawing) "Drawing" else "Ready", color = Color.White, style = MaterialTheme.typography.labelMedium)
                        IconButton(onClick = {
                            isExpanded = !isExpanded
                            setPanelFocusable(isExpanded)
                        }) { Text(if (isExpanded) "−" else "+", color = Color.White) }
                        IconButton(onClick = { stopSelf() }) { Icon(Icons.Default.Close, null, tint = Color(0xFF9CA3AF)) }
                    }
                    if (isExpanded) {
                        Column(
                            modifier = Modifier.widthIn(min = 260.dp, max = 320.dp)
                                .heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("FlipaClip timeline", color = Color.White, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "In Studio, select the first OR last frame of the range, then enter both frame numbers.",
                                color = Color(0xFFD1D5DB),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = rangeStartText,
                                    onValueChange = { value -> if (value.isEmpty() || value.all(Char::isDigit)) rangeStartText = value },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("Start") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                )
                                OutlinedTextField(
                                    value = rangeEndText,
                                    onValueChange = { value -> if (value.isEmpty() || value.all(Char::isDigit)) rangeEndText = value },
                                    modifier = Modifier.weight(1f),
                                    label = { Text("End") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                                )
                            }
                            Button(
                                onClick = { selectFrameRangeFromOverlay() },
                                enabled = !isDrawing && !isSelectingRange &&
                                    rangeStartText.toIntOrNull()?.let { it > 0 } == true &&
                                    rangeEndText.toIntOrNull()?.let { it > (rangeStartText.toIntOrNull() ?: Int.MAX_VALUE) } == true,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (isSelectingRange) "Selecting…" else "Select frame range") }
                            Text(rangeStatus, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)

                            Text("Native frame duplication", color = Color.White, style = MaterialTheme.typography.titleSmall)
                            Button(
                                onClick = { duplicateSelectedLastFrameFromOverlay() },
                                enabled = !isDrawing && !isSelectingRange && !isTimelineActionPending &&
                                    !isLayerActionPending && AutoDrawAccessibilityService.instance != null,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (isTimelineActionPending) "Duplicating frame…" else "Duplicate selected final frame") }
                            Text(
                                duplicateFrameStatus,
                                color = Color(0xFFD1D5DB),
                                style = MaterialTheme.typography.bodySmall
                            )

                            Text("Selected cel exposure", color = Color.White, style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(
                                value = exposureTargetFrameText,
                                onValueChange = { value ->
                                    if (value.isEmpty() || value.all(Char::isDigit)) exposureTargetFrameText = value
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Extend through frame") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                enabled = !isDrawing && !isSelectingRange && !isTimelineActionPending &&
                                    !isLayerActionPending
                            )
                            Button(
                                onClick = { extendSelectedCelExposureFromOverlay() },
                                enabled = !isDrawing && !isSelectingRange && !isTimelineActionPending &&
                                    !isLayerActionPending && AutoDrawAccessibilityService.instance != null &&
                                    exposureTargetFrameText.toIntOrNull()?.let { it > 0 } == true,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (isTimelineActionPending) "Stretching exposure…" else "Extend selected cel exposure") }
                            Text(exposureStatus, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)

                            Text("Selected frame range actions", color = Color.White, style = MaterialTheme.typography.titleSmall)
                            val timelineControlsEnabled = !isDrawing && !isSelectingRange &&
                                !isTimelineActionPending && !isLayerActionPending &&
                                AutoDrawAccessibilityService.instance != null
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { runSelectedRangeAction(FlipaClipControlRole.GROUP_FRAMES, "Group") },
                                    enabled = timelineControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Group") }
                                Button(
                                    onClick = { runSelectedRangeAction(FlipaClipControlRole.UNGROUP_FRAMES, "Ungroup") },
                                    enabled = timelineControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Ungroup") }
                                Button(
                                    onClick = { runSelectedRangeAction(FlipaClipControlRole.SPLIT_FRAMES, "Split") },
                                    enabled = timelineControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Split") }
                            }
                            Text(timelineActionStatus, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)

                            FlipaClipTransformControls(
                                canvasRect = RectF(boxLeft, boxTop, boxLeft + boxWidth, boxTop + boxHeight),
                                enabled = canvasBoundsCalibrated && !isCalibrating && !isDrawing &&
                                    !isSelectingRange && !isTimelineActionPending && !isLayerActionPending
                            )

                            Text("Selected layer properties", color = Color.White, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Select exactly one numbered layer and open its properties sheet in FlipaClip. Each action is applied only when the live layer and control are uniquely identified.",
                                color = Color(0xFFD1D5DB),
                                style = MaterialTheme.typography.bodySmall
                            )
                            val layerControlsEnabled = !isDrawing && !isSelectingRange &&
                                !isLayerActionPending && AutoDrawAccessibilityService.instance != null
                            OutlinedTextField(
                                value = layerRenameText,
                                onValueChange = { layerRenameText = it.take(32) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("New layer name") },
                                singleLine = true,
                                enabled = layerControlsEnabled
                            )
                            Button(
                                onClick = { renameSelectedLayerFromOverlay() },
                                enabled = layerControlsEnabled && layerRenameText.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (isLayerActionPending) "Verifying…" else "Rename selected layer") }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { runLayerToggle(FlipaClipControlRole.LAYER_VISIBILITY, "Layer visibility") },
                                    enabled = layerControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Visibility") }
                                Button(
                                    onClick = { runLayerToggle(FlipaClipControlRole.LAYER_LOCK, "Lock") },
                                    enabled = layerControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Lock") }
                                Button(
                                    onClick = { runLayerToggle(FlipaClipControlRole.GUIDE_LAYER, "Guide layer") },
                                    enabled = layerControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Guide") }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Button(
                                    onClick = { runLayerToggle(FlipaClipControlRole.ALPHA_LOCK, "Alpha lock") },
                                    enabled = layerControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Alpha lock") }
                                Button(
                                    onClick = { runLayerToggle(FlipaClipControlRole.CLIPPING_MASK, "Clipping mask") },
                                    enabled = layerControlsEnabled,
                                    modifier = Modifier.weight(1f)
                                ) { Text("Clipping mask") }
                            }
                            Text("Opacity: " + layerOpacityPercent.toInt() + "%", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                            Slider(
                                value = layerOpacityPercent,
                                onValueChange = { layerOpacityPercent = it },
                                valueRange = 0f..100f,
                                enabled = !isDrawing && !isSelectingRange && !isLayerActionPending
                            )
                            Button(
                                onClick = { applyLayerOpacity() },
                                enabled = layerControlsEnabled,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (isLayerActionPending) "Verifying…" else "Apply opacity") }
                            Text(layerActionStatus, color = Color(0xFFD1D5DB), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun CalibrationOverlay() {
        if (!isCalibrating) return
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(Color(0x333B82F6), Offset(boxLeft, boxTop), Size(boxWidth, boxHeight))
                drawRect(Color(0xFF60A5FA), Offset(boxLeft, boxTop), Size(boxWidth, boxHeight), style = Stroke(width = 4f))
            }
            Surface(color = Color(0xCC111827), shape = RoundedCornerShape(12.dp), modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 110.dp)) {
                Text("B=Brush · F=Bucket · L=Layer · +=Next · C=Copy · P=Paste", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
            PinHandle(boxLeft, boxTop, Color(0xFF3B82F6), "") { dx, dy -> boxLeft += dx; boxTop += dy }
            PinHandle(boxLeft + boxWidth, boxTop + boxHeight, Color(0xFF10B981), "") { dx, dy -> boxWidth = (boxWidth + dx).coerceAtLeast(160f); boxHeight = (boxHeight + dy).coerceAtLeast(160f) }
            PinHandle(brushX, brushY, Color(0xFFEC4899), "B") { dx, dy -> brushX += dx; brushY += dy }
            PinHandle(bucketX, bucketY, Color(0xFF8B5CF6), "F") { dx, dy -> bucketX += dx; bucketY += dy }
            PinHandle(nextBtnX, nextBtnY, Color(0xFFF59E0B), "+") { dx, dy -> nextBtnX += dx; nextBtnY += dy }
            PinHandle(copyX, copyY, Color(0xFF06B6D4), "C") { dx, dy -> copyX += dx; copyY += dy }
            PinHandle(pasteX, pasteY, Color(0xFF14B8A6), "P") { dx, dy -> pasteX += dx; pasteY += dy }
            PinHandle(layerX, layerY, Color(0xFF6366F1), "L") { dx, dy -> layerX += dx; layerY += dy }
        }
    }

    @Composable
    private fun PinHandle(x: Float, y: Float, color: Color, label: String, onDrag: (Float, Float) -> Unit) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset((x - 18f).roundToInt(), (y - 18f).roundToInt()) }
                .size(36.dp).background(color, CircleShape).border(2.dp, Color.White, CircleShape)
                .pointerInput(Unit) { detectDragGestures { change, drag -> change.consume(); onDrag(drag.x, drag.y) } }
        ) { if (label.isNotEmpty()) Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall) }
    }

    override fun onDestroy() {
        saveCalibration(); isRunning = false
        AutoDrawAccessibilityService.instance?.cancelDrawing()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        runCatching { windowManager.removeView(panelView) }; runCatching { windowManager.removeView(guideView) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

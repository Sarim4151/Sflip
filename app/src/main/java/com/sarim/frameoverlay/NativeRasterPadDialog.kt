package com.sarim.frameoverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.view.MotionEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.sarim.frameoverlay.brush.RasterBrushPresets
import com.sarim.frameoverlay.brush.RasterDabBrushEngine
import com.sarim.frameoverlay.brush.RasterStrokeInput
import com.sarim.frameoverlay.brush.RasterUndoHistory
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.parser.ProductionPlanArtworkMaterializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private val PAD_PALETTE = listOf(
    AndroidColor.rgb(24, 26, 36),
    AndroidColor.rgb(218, 68, 83),
    AndroidColor.rgb(246, 187, 66),
    AndroidColor.rgb(72, 168, 104),
    AndroidColor.rgb(59, 130, 246),
    AndroidColor.rgb(156, 98, 214),
    AndroidColor.rgb(245, 202, 158),
    AndroidColor.WHITE,
)

/**
 * Persists a user-painted raster bitmap from [NativeRasterPadDialog] into app-private storage
 * and binds it to [celId] with SHA-256 provenance and an atomic checkpoint.
 */
internal object NativeRasterCelSaver {
    fun saveCanvasBitmapToCel(
        context: Context,
        plan: AnimationProductionPlan,
        celId: String,
        bitmap: Bitmap,
        author: String = "User-drawn in Sflip",
        license: String = "User-owned",
    ): AnimationProductionPlan {
        require(!bitmap.isRecycled) { "Canvas bitmap is recycled." }
        val tempFile = File(context.cacheDir, "sflip-pad-$celId-${System.currentTimeMillis()}.png")
        return try {
            FileOutputStream(tempFile).use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    "Could not encode painted raster cel to PNG."
                }
            }
            ProductionPlanArtworkMaterializer.bindUserImageToCel(
                context = context,
                plan = plan,
                celId = celId,
                sourceFile = tempFile,
                mimeType = "image/png",
                author = author,
                license = license,
            )
        } finally {
            tempFile.delete()
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun NativeRasterPadDialog(
    plan: AnimationProductionPlan,
    cel: AnimationCelPlan,
    onDismiss: () -> Unit,
    onSaved: (AnimationProductionPlan) -> Unit,
    frameCacheOverride: FrameCacheManager? = null,
    undoHistoryOverride: RasterUndoHistory? = null,
    onCanvasVersionChanged: ((Int) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stageW = plan.stage.widthPx.coerceIn(64, 1920)
    val stageH = plan.stage.heightPx.coerceIn(64, 1920)

    val padCacheDir = remember(plan.id, cel.id) {
        File(context.cacheDir, "sflip-raster-pad/${plan.id}-${cel.id}").apply { mkdirs() }
    }
    val frameCache = remember(padCacheDir, frameCacheOverride) {
        frameCacheOverride ?: FrameCacheManager(padCacheDir, scope = scope, maxRamBytes = 12 * 1024 * 1024)
    }
    val engine = remember { RasterDabBrushEngine() }
    val undoHistory = remember(undoHistoryOverride) {
        undoHistoryOverride ?: RasterUndoHistory(maxBytes = 12L * 1024 * 1024, maxEntries = 32)
    }

    var selectedPreset by remember { mutableStateOf(RasterBrushPresets.INK_PEN) }
    var selectedColor by remember { mutableIntStateOf(PAD_PALETTE.first()) }
    var alphaLock by remember { mutableStateOf(false) }
    var canvasVersion by remember { mutableIntStateOf(0) }
    var displayBitmap by remember {
        mutableStateOf(Bitmap.createBitmap(stageW, stageH, Bitmap.Config.ARGB_8888))
    }
    var viewSize by remember { mutableStateOf(IntSize(1, 1)) }
    val activePoints = remember { mutableListOf<TouchPoint>() }
    var activeIsStylus by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        frameCache.putFrame(cel.layerId, cel.startFrame, displayBitmap.copy(Bitmap.Config.ARGB_8888, true))
        onDispose {
            engine.release()
            if (undoHistoryOverride == null) {
                undoHistory.clear()
            }
            if (frameCacheOverride == null) {
                padCacheDir.deleteRecursively()
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = {
            Column {
                Text("Paint Cel: ${cel.id}", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Frames ${cel.startFrame}..${cel.endFrameExclusive - 1} • ${cel.artworkBrief ?: "Original raster cel"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Brush presets
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RasterBrushPresets.ALL.forEach { preset ->
                        FilterChip(
                            modifier = Modifier.testTag("raster_pad_preset_${preset.id}"),
                            selected = selectedPreset.id == preset.id,
                            onClick = { selectedPreset = preset },
                            label = { Text(preset.name, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }

                // Color palette + Alpha Lock + Undo/Redo
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PAD_PALETTE.forEachIndexed { index, argb ->
                        val isSelected = selectedColor == argb && !selectedPreset.isEraser
                        Box(
                            modifier = Modifier
                                .testTag("raster_pad_color_$index")
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = CircleShape,
                                )
                                .clickable {
                                    selectedColor = argb
                                    if (selectedPreset.isEraser) selectedPreset = RasterBrushPresets.INK_PEN
                                },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        modifier = Modifier.testTag("raster_pad_alpha_lock"),
                        selected = alphaLock,
                        onClick = { alphaLock = !alphaLock },
                        label = { Text("Alpha Lock", style = MaterialTheme.typography.labelSmall) },
                    )
                    OutlinedButton(
                        modifier = Modifier.testTag("raster_pad_undo"),
                        enabled = undoHistory.canUndo && !isSaving,
                        onClick = {
                            scope.launch {
                                undoHistory.undo(frameCache)
                                frameCache.getFrame(cel.layerId, cel.startFrame)?.let { updated ->
                                    displayBitmap = updated.copy(Bitmap.Config.ARGB_8888, true)
                                    canvasVersion++
                                    onCanvasVersionChanged?.invoke(canvasVersion)
                                }
                            }
                        },
                    ) { Text("Undo") }
                    OutlinedButton(
                        modifier = Modifier.testTag("raster_pad_redo"),
                        enabled = undoHistory.canRedo && !isSaving,
                        onClick = {
                            scope.launch {
                                undoHistory.redo(frameCache)
                                frameCache.getFrame(cel.layerId, cel.startFrame)?.let { updated ->
                                    displayBitmap = updated.copy(Bitmap.Config.ARGB_8888, true)
                                    canvasVersion++
                                    onCanvasVersionChanged?.invoke(canvasVersion)
                                }
                            }
                        },
                    ) { Text("Redo") }
                }

                // Interactive raster canvas reading real Android MotionEvent telemetry
                val aspect = (stageW.toFloat() / stageH.toFloat()).coerceIn(0.6f, 2.0f)
                Box(
                    modifier = Modifier
                        .testTag("raster_pad_canvas")
                        .fillMaxWidth()
                        .aspectRatio(aspect)
                        .background(Color.White)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                        .onSizeChanged { viewSize = it }
                        .pointerInteropFilter { event ->
                            if (viewSize.width <= 0 || viewSize.height <= 0) return@pointerInteropFilter false
                            val sx = stageW.toFloat() / viewSize.width.toFloat()
                            val sy = stageH.toFloat() / viewSize.height.toFloat()
                            when (event.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    activePoints.clear()
                                    val toolType = event.getToolType(0)
                                    activeIsStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS ||
                                        toolType == MotionEvent.TOOL_TYPE_ERASER
                                    activePoints += TouchPoint(
                                        x = event.x * sx,
                                        y = event.y * sy,
                                        pressure = event.pressure,
                                        tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                                        orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                                        timestamp = event.eventTime,
                                    )
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    for (i in 0 until event.historySize) {
                                        activePoints += TouchPoint(
                                            x = event.getHistoricalX(i) * sx,
                                            y = event.getHistoricalY(i) * sy,
                                            pressure = event.getHistoricalPressure(i),
                                            tilt = event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, i),
                                            orientation = event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, i),
                                            timestamp = event.getHistoricalEventTime(i),
                                        )
                                    }
                                    activePoints += TouchPoint(
                                        x = event.x * sx,
                                        y = event.y * sy,
                                        pressure = event.pressure,
                                        tilt = event.getAxisValue(MotionEvent.AXIS_TILT),
                                        orientation = event.getAxisValue(MotionEvent.AXIS_ORIENTATION),
                                        timestamp = event.eventTime,
                                    )
                                    true
                                }
                                MotionEvent.ACTION_UP -> {
                                    val strokePoints = ArrayList(activePoints)
                                    activePoints.clear()
                                    val isStylus = activeIsStylus
                                    val preset = selectedPreset
                                    val color = selectedColor
                                    val lock = alphaLock
                                    scope.launch {
                                        engine.renderStrokeToCel(
                                            frameCache = frameCache,
                                            layerId = cel.layerId,
                                            frameIndex = cel.startFrame,
                                            stageWidth = stageW,
                                            stageHeight = stageH,
                                            input = RasterStrokeInput(
                                                points = strokePoints,
                                                isStylus = isStylus,
                                                color = color,
                                                preset = preset,
                                            ),
                                            alphaLock = lock,
                                            undoHistory = undoHistory,
                                        )
                                        frameCache.getFrame(cel.layerId, cel.startFrame)?.let { updated ->
                                            displayBitmap = updated.copy(Bitmap.Config.ARGB_8888, true)
                                            canvasVersion++
                                            onCanvasVersionChanged?.invoke(canvasVersion)
                                        }
                                    }
                                    true
                                }
                                MotionEvent.ACTION_CANCEL -> {
                                    activePoints.clear()
                                    true
                                }
                                else -> false
                            }
                        },
                ) {
                    val version = canvasVersion
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        @Suppress("UNUSED_EXPRESSION")
                        version
                        drawImage(
                            image = displayBitmap.asImageBitmap(),
                            dstOffset = IntOffset.Zero,
                            dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                modifier = Modifier.testTag("raster_pad_save"),
                enabled = !isSaving,
                onClick = {
                    isSaving = true
                    scope.launch {
                        val updatedPlan = withContext(Dispatchers.IO) {
                            val latest = frameCache.getFrame(cel.layerId, cel.startFrame) ?: displayBitmap
                            NativeRasterCelSaver.saveCanvasBitmapToCel(
                                context = context,
                                plan = plan,
                                celId = cel.id,
                                bitmap = latest,
                            )
                        }
                        isSaving = false
                        onSaved(updatedPlan)
                    }
                },
            ) { Text(if (isSaving) "Saving..." else "Save Cel to Plan") }
        },
        dismissButton = {
            TextButton(modifier = Modifier.testTag("raster_pad_cancel"), enabled = !isSaving, onClick = onDismiss) { Text("Cancel") }
        },
    )
}

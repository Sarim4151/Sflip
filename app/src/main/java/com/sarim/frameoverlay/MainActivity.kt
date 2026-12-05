package com.sarim.frameoverlay

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.donnclab.kinetiframe.core.document.StageDimensions
import com.sarim.frameoverlay.model.AiModelProvider
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.BackgroundMode
import com.sarim.frameoverlay.model.CharacterSheet
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.EyeStyle
import com.sarim.frameoverlay.model.FlipaClipDrawConfig
import com.sarim.frameoverlay.model.FlipaClipTool
import com.sarim.frameoverlay.model.FlipaClipTransformAction
import com.sarim.frameoverlay.model.buildFlipaClipBrushProperties
import com.sarim.frameoverlay.model.buildFlipaClipToolOptions
import com.sarim.frameoverlay.model.HairStyle
import com.sarim.frameoverlay.model.OutfitStyle
import com.sarim.frameoverlay.parser.AudioTrackImport
import com.sarim.frameoverlay.parser.AudioTrackKind
import com.sarim.frameoverlay.parser.AiScriptClient
import com.sarim.frameoverlay.parser.AnimationProductionPlanJsonParser
import com.sarim.frameoverlay.parser.AssetBank
import com.sarim.frameoverlay.parser.FrameLoader
import com.sarim.frameoverlay.parser.KinetiFrameProductionPlanImporter
import com.sarim.frameoverlay.parser.KinetiFrameProjectImporter
import com.sarim.frameoverlay.parser.LoadedAnimationDocument
import com.sarim.frameoverlay.parser.ImageToStrokesConverter
import com.sarim.frameoverlay.parser.ObjectCatalog
import com.sarim.frameoverlay.parser.ProductionPlanArtworkMaterializer
import com.sarim.frameoverlay.parser.ScriptSceneGenerator
import com.sarim.frameoverlay.pipeline.AutomaticFrameScheduler
import com.sarim.frameoverlay.pipeline.ContinuityQualityReport
import com.sarim.frameoverlay.pipeline.NativeAnimationPipelineRunner
import com.sarim.frameoverlay.pipeline.TimingCadence
import com.sarim.frameoverlay.service.AutoDrawAccessibilityService
import com.sarim.frameoverlay.service.FlipaClipProductionPlanAdapter
import com.sarim.frameoverlay.service.OverlayService
import com.sarim.frameoverlay.service.FlipaClipUiSnapshot
import com.sarim.frameoverlay.service.FlipaClipVisualTextDetection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AssetBank.init(this)
        window.statusBarColor = android.graphics.Color.rgb(9, 12, 22)
        window.navigationBarColor = android.graphics.Color.rgb(9, 12, 22)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            SflipTheme {
                MainAppScreen()
            }
        }
    }
}

@Composable
private fun MainAppScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var hasOverlayPerm by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var hasAccessibility by remember { mutableStateOf(AutoDrawAccessibilityService.instance != null) }
    var overlayActive by remember { mutableStateOf(OverlayService.isRunning) }
    var uiSnapshot by remember { mutableStateOf(AutoDrawAccessibilityService.latestUiSnapshot) }
    var uiScreenshot by remember { mutableStateOf(AutoDrawAccessibilityService.latestFlipaClipScreenshot) }
    var screenshotCapturedAt by remember { mutableStateOf(AutoDrawAccessibilityService.latestScreenshotCapturedAtEpochMs) }
    var visualTextDetections by remember { mutableStateOf(AutoDrawAccessibilityService.latestVisualTextDetections) }
    var visualUiProfile by remember { mutableStateOf(AutoDrawAccessibilityService.latestVisualUiProfile) }

    var activeProject by remember { mutableStateOf(FrameLoader.currentProject) }
    var activeProductionPlan by remember { mutableStateOf(FrameLoader.currentProductionPlan) }

    var scriptText by remember { mutableStateOf(ScriptSceneGenerator.DEFAULT_SCRIPT) }
    var pendingAudioImports by remember { mutableStateOf<List<AudioTrackImport>>(emptyList()) }
    var selectedAudioKind by remember { mutableStateOf(AudioTrackKind.BACKGROUND_MUSIC) }
    var selectedSoundEffectTrack by remember { mutableIntStateOf(1) }
    var audioStartFrameText by remember { mutableStateOf("0") }
    var audioSourceText by remember { mutableStateOf("User-provided") }
    var audioLicenseText by remember { mutableStateOf("Unverified") }
    var audioAttributionText by remember { mutableStateOf("") }
    var fps by remember { mutableIntStateOf(24) }
    var selectedStage by remember { mutableStateOf(AnimationStage(1920, 1080)) }
    var defaultDurationSec by remember { mutableFloatStateOf(1.0f) }

    var selectedProvider by remember { mutableStateOf(AiModelProvider.GEMINI) }
    var apiKeyOrUrl by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf(AiModelProvider.GEMINI.defaultModel) }
    var isGeneratingAi by remember { mutableStateOf(false) }
    var isGeneratingPlan by remember { mutableStateOf(false) }
    var isImportingToStudio by remember { mutableStateOf(false) }
    var studioImportProgress by remember { mutableIntStateOf(0) }
    var isImportingPlanToStudio by remember { mutableStateOf(false) }
    var planImportProgress by remember { mutableIntStateOf(0) }
    var isCompilingPlanForFlipaClip by remember { mutableStateOf(false) }
    var selectedCadence by remember { mutableStateOf(TimingCadence.TWOS) }
    var isRunningNativePipeline by remember { mutableStateOf(false) }
    var latestContinuityReport by remember { mutableStateOf<ContinuityQualityReport?>(null) }
    var pendingCelForPad by remember { mutableStateOf<AnimationCelPlan?>(null) }
    var pendingCelIdForImageImport by remember { mutableStateOf<String?>(null) }

    var bgMode by remember { mutableStateOf(FrameLoader.drawConfig.backgroundMode) }
    var enableBucketFill by remember { mutableStateOf(FrameLoader.drawConfig.enableBucketFill) }
    var enableAutoColorSwitch by remember { mutableStateOf(FrameLoader.drawConfig.enableAutoColorSwitch) }
    var enableTwoLayerMode by remember { mutableStateOf(FrameLoader.drawConfig.enableTwoLayerMode) }
    var startFromFrame by remember { mutableFloatStateOf(FrameLoader.drawConfig.startFromFrame.toFloat()) }
    var startFromCelText by remember { mutableStateOf(FrameLoader.drawConfig.startFromCel?.toString().orEmpty()) }
    var nextFrameDelayMs by remember { mutableFloatStateOf(FrameLoader.drawConfig.nextFrameDelayMs.toFloat()) }
    var speedScale by remember { mutableFloatStateOf(FrameLoader.drawConfig.strokeSpeedScale) }
    var brushOptionLabel by remember { mutableStateOf(FrameLoader.drawConfig.toolOptions[FlipaClipTool.BRUSH].orEmpty()) }
    var brushStabilizerText by remember { mutableStateOf(FrameLoader.drawConfig.brushProperties["stabilizer"]?.toString().orEmpty()) }
    var brushThicknessText by remember { mutableStateOf(FrameLoader.drawConfig.brushProperties["thickness"]?.toString().orEmpty()) }
    var brushOpacityText by remember { mutableStateOf(FrameLoader.drawConfig.brushProperties["opacity"]?.toString().orEmpty()) }
    var eraserOptionLabel by remember { mutableStateOf(FrameLoader.drawConfig.toolOptions[FlipaClipTool.ERASER].orEmpty()) }
    var bucketOptionLabel by remember { mutableStateOf(FrameLoader.drawConfig.toolOptions[FlipaClipTool.BUCKET].orEmpty()) }
    var useBucketThreshold by remember { mutableStateOf(FrameLoader.drawConfig.bucketThresholdPercent != null) }
    var bucketThresholdPercent by remember { mutableFloatStateOf(FrameLoader.drawConfig.bucketThresholdPercent ?: 50f) }
    var transformActions by remember { mutableStateOf(FrameLoader.drawConfig.transformActions.toSet()) }

    // Premade Asset Bank UI state
    var savedChars by remember { mutableStateOf(AssetBank.getAllCharacters()) }
    var savedStamps by remember { mutableStateOf(AssetBank.getAllStamps()) }
    var newCharName by remember { mutableStateOf("") }
    var newCharFemale by remember { mutableStateOf(false) }
    var newCharHair by remember { mutableStateOf(HairStyle.SPIKY_BANGS) }
    var newCharOutfit by remember { mutableStateOf(OutfitStyle.HOODIE) }
    var newCharCape by remember { mutableStateOf(false) }
    var stampNameInput by remember { mutableStateOf("my_stamp") }

    fun syncConfig() {
        FrameLoader.drawConfig = FlipaClipDrawConfig(
            backgroundMode = bgMode,
            enableBucketFill = enableBucketFill,
            enableAutoColorSwitch = enableAutoColorSwitch,
            enableTwoLayerMode = enableTwoLayerMode,
            startFromFrame = startFromFrame.roundToInt(),
            startFromCel = startFromCelText.trim().toIntOrNull(),
            nextFrameDelayMs = nextFrameDelayMs.roundToInt().toLong(),
            strokeSpeedScale = speedScale,
            toolOptions = buildFlipaClipToolOptions(brushOptionLabel, bucketOptionLabel, eraserOptionLabel),
            brushProperties = buildFlipaClipBrushProperties(
                brushStabilizerText, brushThicknessText, brushOpacityText
            ),
            bucketThresholdPercent = if (enableBucketFill && useBucketThreshold) bucketThresholdPercent else null,
            transformActions = FlipaClipTransformAction.values().filter { it in transformActions }
        )
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasOverlayPerm = Settings.canDrawOverlays(context)
                hasAccessibility = AutoDrawAccessibilityService.instance != null
                overlayActive = OverlayService.isRunning
                uiSnapshot = AutoDrawAccessibilityService.instance?.refreshUiCatalog()
                    ?: AutoDrawAccessibilityService.latestUiSnapshot
                uiScreenshot = AutoDrawAccessibilityService.latestFlipaClipScreenshot
                screenshotCapturedAt = AutoDrawAccessibilityService.latestScreenshotCapturedAtEpochMs
                visualTextDetections = AutoDrawAccessibilityService.latestVisualTextDetections
                visualUiProfile = AutoDrawAccessibilityService.latestVisualUiProfile
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            FrameLoader.loadDocumentFromUri(context, uri).onSuccess { doc ->
                when (doc) {
                    is LoadedAnimationDocument.VectorProject -> {
                        activeProject = doc.project; startFromFrame = 0f; savedChars = AssetBank.getAllCharacters(); savedStamps = AssetBank.getAllStamps(); syncConfig()
                        Toast.makeText(context, "Loaded ${doc.project.name} (${doc.project.frames.size}f)", Toast.LENGTH_SHORT).show()
                    }
                    is LoadedAnimationDocument.ProductionPlan -> {
                        activeProductionPlan = doc.plan
                        fps = doc.plan.fps.coerceIn(1, 30)
                        selectedStage = doc.plan.stage
                        Toast.makeText(context, "Loaded production plan: ${doc.plan.name} (${doc.plan.totalFrames}f @ ${doc.plan.fps}fps)", Toast.LENGTH_LONG).show()
                    }
                }
            }.onFailure { err -> Toast.makeText(context, err.message ?: "Failed", Toast.LENGTH_LONG).show() }
        }
    }

    val celImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val celId = pendingCelIdForImageImport
        val plan = activeProductionPlan
        pendingCelIdForImageImport = null
        if (uri != null && celId != null && plan != null) {
            scope.launch {
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val mimeType = context.contentResolver.getType(uri)
                            ?.takeIf { it in setOf("image/png", "image/jpeg", "image/webp") }
                            ?: "image/png"
                        val tempFile = File(context.cacheDir, "sflip-import-$celId-${System.currentTimeMillis()}.img")
                        try {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                tempFile.outputStream().use { output -> input.copyTo(output) }
                            } ?: error("Could not open selected image.")
                            ProductionPlanArtworkMaterializer.bindUserImageToCel(
                                context = context,
                                plan = plan,
                                celId = celId,
                                sourceFile = tempFile,
                                mimeType = mimeType,
                            )
                        } finally {
                            tempFile.delete()
                        }
                    }
                }
                result.onSuccess { updated ->
                    activeProductionPlan = updated
                    latestContinuityReport = null
                    Toast.makeText(context, "Bound user artwork to cel '$celId'.", Toast.LENGTH_SHORT).show()
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Could not bind image to cel.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val imageTracePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            ImageToStrokesConverter.convertUriToProject(context, uri, "Traced Image").onSuccess { proj ->
                activeProject = proj; startFromFrame = 0f
                savedStamps = AssetBank.getAllStamps(); syncConfig()
                Toast.makeText(context, "Traced image & auto-saved to Asset Bank!", Toast.LENGTH_SHORT).show()
            }.onFailure { err -> Toast.makeText(context, err.message ?: "Image trace failed", Toast.LENGTH_LONG).show() }
        }
    }

    val stampPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            FrameLoader.importAsPremadeStamp(context, uri, stampNameInput).onSuccess { asset ->
                savedStamps = AssetBank.getAllStamps()
                Toast.makeText(context, "Saved premade stamp '${asset.id}'", Toast.LENGTH_SHORT).show()
            }.onFailure { err -> Toast.makeText(context, err.message ?: "Import failed", Toast.LENGTH_LONG).show() }
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val startFrame = audioStartFrameText.toIntOrNull()
            if (startFrame == null || startFrame < 0) {
                Toast.makeText(context, "Enter a valid non-negative start frame.", Toast.LENGTH_LONG).show()
            } else {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
                val displayName = runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment ?: "audio"
                val trackIndex = if (selectedAudioKind == AudioTrackKind.BACKGROUND_MUSIC) 0 else selectedSoundEffectTrack
                runCatching {
                    AudioTrackImport(
                        uri = uri.toString(),
                        displayName = displayName,
                        kind = selectedAudioKind,
                        trackIndex = trackIndex,
                        startFrame = startFrame,
                        source = audioSourceText.trim(),
                        license = audioLicenseText.trim(),
                        attribution = audioAttributionText.trim()
                    )
                }.onSuccess { pendingAudioImports = pendingAudioImports + it }
                    .onFailure { error ->
                        Toast.makeText(context, error.message ?: "Could not queue audio file.", Toast.LENGTH_LONG).show()
                    }
            }
        }
    }

    val canNavigateAway = !isImportingToStudio

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize()
                .background(SflipBackdrop)
                .padding(innerPadding)
        ) {
            SflipGlassSurface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                shape = RoundedCornerShape(26.dp)
            ) {
                ScrollableTabRow(
                    selectedTabIndex = selectedTab,
                    edgePadding = 8.dp,
                    containerColor = Color.Transparent,
                    divider = {},
                    indicator = {}
                ) {
                    Tab(selected = selectedTab == 0, enabled = canNavigateAway, onClick = { selectedTab = 0 }, text = { Text("Studio", maxLines = 1, softWrap = false) })
                    Tab(selected = selectedTab == 1, enabled = canNavigateAway, onClick = { selectedTab = 1 }, text = { Text("Asset Bank", maxLines = 1, softWrap = false) })
                    Tab(selected = selectedTab == 2, enabled = canNavigateAway, onClick = { selectedTab = 2 }, text = { Text("FlipaClip", maxLines = 1, softWrap = false) })
                    Tab(selected = selectedTab == 3, enabled = canNavigateAway, onClick = { selectedTab = 3 }, text = { Text("Audio", maxLines = 1, softWrap = false) })
                    Tab(selected = false, enabled = canNavigateAway, onClick = {
                        context.startActivity(android.content.Intent(context, com.donnclab.kinetiframe.MainActivity::class.java))
                    }, text = { Text("Animation Studio", maxLines = 1, softWrap = false) })
                }
            }

            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { filePicker.launch(arrayOf("application/json", "image/svg+xml", "text/plain", "*/*")) }
                            ) { Text("Import JSON/SVG/QD") }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = { imageTracePicker.launch(arrayOf("image/*")) }
                            ) { Text("Trace Reference Image") }
                        }

                        OutlinedTextField(
                            value = scriptText, onValueChange = { scriptText = it },
                            label = { Text("Scene Script (use saved characters & 50+ objects)") },
                            minLines = 5, maxLines = 10, modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("FPS:")
                            listOf(12, 24).forEach { targetFps ->
                                FilterChip(selected = fps == targetFps, onClick = { fps = targetFps }, label = { Text("${targetFps}fps") })
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            Text("Stage:")
                            listOf(
                                "Landscape 16:9" to AnimationStage(1920, 1080),
                                "Portrait 9:16" to AnimationStage(1080, 1920),
                                "Square 1:1" to AnimationStage(1080, 1080),
                            ).forEach { (label, preset) ->
                                FilterChip(
                                    selected = selectedStage == preset,
                                    onClick = { selectedStage = preset },
                                    label = { Text(label) }
                                )
                            }
                        }

                        Text("Default scene duration: ${"%.1f".format(defaultDurationSec)}s (${(defaultDurationSec * fps).roundToInt()} frames)")
                        Slider(value = defaultDurationSec, onValueChange = { defaultDurationSec = it }, valueRange = 0.5f..3.0f)

                        OutlinedButton(
                            enabled = !isGeneratingAi && !isGeneratingPlan && apiKeyOrUrl.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                isGeneratingPlan = true
                                scope.launch {
                                    val result = AiScriptClient.generateProductionPlanWithModel(
                                        provider = selectedProvider,
                                        apiKeyOrUrl = apiKeyOrUrl,
                                        modelName = modelName,
                                        script = scriptText,
                                        framesPerScene = (defaultDurationSec * fps).roundToInt(),
                                        fps = fps,
                                        stage = selectedStage
                                    )
                                    isGeneratingPlan = false
                                    result.onSuccess { plan ->
                                        FrameLoader.setProductionPlan(plan)
                                        activeProductionPlan = plan
                                        val summary = AnimationProductionPlanJsonParser.summarize(plan)
                                        Toast.makeText(
                                            context,
                                            "Production plan ready: ${summary.sceneCount} scenes, ${summary.celCount} cels (${summary.readyAssetCelCount} ready assets, ${summary.pendingBriefCelCount} briefs).",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, err.message ?: "Plan generation failed", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        ) { if (isGeneratingPlan) CircularProgressIndicator(modifier = Modifier.height(18.dp)) else Text("Generate AI Production Plan") }

                        NativeAiStudioCard(
                            fps = fps,
                            stage = selectedStage,
                            cadence = selectedCadence,
                            activePlan = activeProductionPlan,
                            onPlanReady = { updatedPlan ->
                                activeProductionPlan = updatedPlan
                                latestContinuityReport = null
                            },
                        )

                        activeProductionPlan?.let { plan ->
                            val summary = remember(plan) { AnimationProductionPlanJsonParser.summarize(plan) }
                            val pendingCels = remember(plan) { ProductionPlanArtworkMaterializer.pendingArtworkBriefs(plan) }
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Production Plan: ${plan.name}", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${plan.fps} fps • ${plan.stage.widthPx}×${plan.stage.heightPx} • ${plan.totalFrames} frames",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "${summary.sceneCount} scenes, ${summary.shotCount} shots, ${summary.subjectCount} subjects, ${summary.layerCount} layers, ${summary.celCount} cels (${summary.heldExposureFrames} held)",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "Artwork cels: ${summary.readyAssetCelCount}/${summary.celCount} raster ready, ${summary.pendingBriefCelCount} pending briefs" +
                                            if (summary.audioClipCount > 0) " • ${summary.audioClipCount} audio clips" else "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        TimingCadence.values().forEach { cadence ->
                                            FilterChip(
                                                selected = selectedCadence == cadence,
                                                onClick = { selectedCadence = cadence },
                                                label = { Text(cadence.name.replace('_', ' ')) },
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        enabled = !isRunningNativePipeline && !isImportingPlanToStudio,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            runCatching {
                                                AutomaticFrameScheduler.schedule(plan, cadence = selectedCadence)
                                            }.onSuccess { scheduled ->
                                                activeProductionPlan = scheduled.updatedPlan
                                                latestContinuityReport = null
                                                Toast.makeText(
                                                    context,
                                                    "Scheduled ${scheduled.generatedCels.size} new cel(s) across ${scheduled.timelineSegments.size} native segment(s); ${scheduled.missingArtworkRequirements.size} cel(s) need artwork.",
                                                    Toast.LENGTH_LONG,
                                                ).show()
                                            }.onFailure { err ->
                                                Toast.makeText(context, err.message ?: "Scheduling failed.", Toast.LENGTH_LONG).show()
                                            }
                                        },
                                    ) {
                                        Text("Schedule Frame-by-Frame Cels (${selectedCadence.name.replace('_', ' ')})")
                                    }
                                    if (summary.warnings.isNotEmpty()) {
                                        Text(
                                            "Warnings (${summary.warnings.size}): ${summary.warnings.first().message}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    if (pendingCels.isNotEmpty()) {
                                        val nextCel = pendingCels.first()
                                        Text(
                                            "${pendingCels.size} cel(s) still require user-imported or studio-drawn raster artwork before native import (AI image generation is disabled). Next: ${nextCel.id} (f${nextCel.startFrame}..${nextCel.endFrameExclusive - 1}).",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Button(
                                                modifier = Modifier.weight(1f),
                                                onClick = { pendingCelForPad = nextCel },
                                            ) {
                                                Text("Paint Next Cel")
                                            }
                                            OutlinedButton(
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    pendingCelIdForImageImport = nextCel.id
                                                    celImagePicker.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
                                                },
                                            ) {
                                                Text("Import Cel Image")
                                            }
                                        }
                                    }
                                    if (!summary.nativeImportReady && summary.nativeImportBlockReason != null) {
                                        Text(
                                            "Native import blocked: ${summary.nativeImportBlockReason}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Button(
                                        enabled = !isRunningNativePipeline && !isImportingPlanToStudio && summary.nativeImportReady,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            isRunningNativePipeline = true
                                            scope.launch {
                                                val result = runCatching {
                                                    NativeAnimationPipelineRunner.run(
                                                        context = context,
                                                        plan = plan,
                                                        scope = scope,
                                                        cadence = selectedCadence,
                                                        resumeFromCheckpoints = true,
                                                    )
                                                }
                                                isRunningNativePipeline = false
                                                result.onSuccess { runResult ->
                                                    activeProductionPlan = runResult.schedule.updatedPlan
                                                    latestContinuityReport = runResult.continuityReport
                                                    if (runResult.blockedByMissingArtwork || runResult.importResult == null) {
                                                        Toast.makeText(
                                                            context,
                                                            "Pipeline paused: ${runResult.schedule.missingArtworkRequirements.size} cel(s) still need artwork.",
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                    } else {
                                                        val report = runResult.continuityReport
                                                        Toast.makeText(
                                                            context,
                                                            "Native pipeline complete: ${runResult.importResult.importedCels} cels, Tech=${if (report?.automatedTechnicalChecksPassed == true) "PASS" else "FAIL"}, Visual=${if (report?.automatedVisualChecksPassed == true) "PASS" else "FAIL"}.",
                                                            Toast.LENGTH_LONG,
                                                        ).show()
                                                        context.startActivity(
                                                            Intent(context, com.donnclab.kinetiframe.MainActivity::class.java)
                                                        )
                                                    }
                                                }.onFailure { error ->
                                                    Toast.makeText(
                                                        context,
                                                        error.message ?: "Native animation pipeline failed.",
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                }
                                            }
                                        },
                                    ) {
                                        if (isRunningNativePipeline) {
                                            CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                            Text(" Running Native Pipeline & QA...")
                                        } else {
                                            Text("Run Native Pipeline, Continuity QA & Open Studio")
                                        }
                                    }
                                    latestContinuityReport?.let { report ->
                                        Text(
                                            "QA (${report.analyzedFrames}f): Technical=${if (report.automatedTechnicalChecksPassed) "PASS" else "FAIL"} • Visual=${if (report.automatedVisualChecksPassed) "PASS" else "FAIL"} • Human Review=Pending • CMF Phone 1=Pending (${report.issues.size} issues)",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    pendingCelForPad?.let { celToPaint ->
                                        NativeRasterPadDialog(
                                            plan = plan,
                                            cel = celToPaint,
                                            onDismiss = { pendingCelForPad = null },
                                            onSaved = { updatedPlan ->
                                                activeProductionPlan = updatedPlan
                                                latestContinuityReport = null
                                                pendingCelForPad = null
                                                Toast.makeText(
                                                    context,
                                                    "Saved painted raster cel '${celToPaint.id}'.",
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                        )
                                    }
                                    OutlinedButton(
                                        enabled = !isImportingPlanToStudio && summary.nativeImportReady,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            isImportingPlanToStudio = true
                                            planImportProgress = 0
                                            scope.launch {
                                                val result = runCatching {
                                                    KinetiFrameProductionPlanImporter.importPlan(context, plan) { completed, total ->
                                                        if (completed % 10 == 0 || completed == total) {
                                                            scope.launch { planImportProgress = completed }
                                                        }
                                                    }
                                                }
                                                isImportingPlanToStudio = false
                                                result.onSuccess { imported ->
                                                    val actorSummary = if (imported.importedActorPlacements > 0) {
                                                        ", ${imported.importedActors} actors (${imported.importedActorPlacements} placements)"
                                                    } else {
                                                        ""
                                                    }
                                                    Toast.makeText(
                                                        context,
                                                        "Imported plan: ${imported.importedCels} cels, ${imported.heldExposureFrames} held frames$actorSummary, ${imported.importedAudioClips} audio clips.",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                    context.startActivity(
                                                        Intent(context, com.donnclab.kinetiframe.MainActivity::class.java)
                                                    )
                                                }.onFailure { error ->
                                                    Toast.makeText(
                                                        context,
                                                        error.message ?: "Could not import production plan.",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        }
                                    ) {
                                        if (isImportingPlanToStudio) {
                                            CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                            Text(" Importing $planImportProgress/${plan.cels.size} cels")
                                        } else {
                                            Text("Import Production Plan to Full Studio")
                                        }
                                    }
                                    if (!summary.flipaClipQueueReady && summary.flipaClipBlockReason != null) {
                                        Text(
                                            "FlipaClip queue blocked: ${summary.flipaClipBlockReason}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    OutlinedButton(
                                        enabled = !isCompilingPlanForFlipaClip && summary.flipaClipQueueReady,
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            isCompilingPlanForFlipaClip = true
                                            scope.launch {
                                                val result = runCatching {
                                                    FlipaClipProductionPlanAdapter.compileFromAssets(context, plan)
                                                }
                                                isCompilingPlanForFlipaClip = false
                                                result.onSuccess { compiled ->
                                                    FrameLoader.setProject(compiled.project)
                                                    activeProject = compiled.project
                                                    startFromFrame = 0f
                                                    syncConfig()
                                                    Toast.makeText(
                                                        context,
                                                        "Compiled plan for FlipaClip: ${compiled.project.frames.size} frames (${compiled.warnings.size} disclosures). Review before live draw.",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }.onFailure { error ->
                                                    Toast.makeText(
                                                        context,
                                                        error.message ?: "Could not compile plan for FlipaClip.",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        }
                                    ) {
                                        if (isCompilingPlanForFlipaClip) {
                                            CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                            Text(" Tracing & Compiling for FlipaClip")
                                        } else {
                                            Text("Compile Plan to FlipaClip Queue")
                                        }
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            enabled = !isGeneratingAi && !isGeneratingPlan && apiKeyOrUrl.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                isGeneratingAi = true
                                scope.launch {
                                    val result = AiScriptClient.generateWithModel(selectedProvider, apiKeyOrUrl, modelName, scriptText, (defaultDurationSec * fps).roundToInt(), fps)
                                    isGeneratingAi = false
                                    result.onSuccess { proj ->
                                        FrameLoader.setProject(proj); activeProject = proj
                                        startFromFrame = 0f; savedChars = AssetBank.getAllCharacters(); savedStamps = AssetBank.getAllStamps(); syncConfig()
                                        val strokeCount = proj.frames.sumOf { it.backgroundStrokes.size + it.foregroundStrokes.size }
                                        val fillCount = proj.frames.sumOf { it.backgroundFills.size + it.foregroundFills.size }
                                        val layerCount = (proj.frames.flatMap { frame ->
                                            (frame.backgroundStrokes + frame.foregroundStrokes).mapNotNull { it.layerIndex } +
                                                (frame.backgroundFills + frame.foregroundFills).mapNotNull { it.layerIndex }
                                        }.maxOrNull() ?: 1)
                                        Toast.makeText(context, "AI draft: ${proj.frames.size} frames, $strokeCount strokes, $fillCount fills, up to $layerCount layers. Review artwork quality before drawing.", Toast.LENGTH_LONG).show()
                                    }.onFailure { err -> Toast.makeText(context, err.message ?: "AI failed", Toast.LENGTH_LONG).show() }
                                }
                            }
                        ) { if (isGeneratingAi) CircularProgressIndicator(modifier = Modifier.height(18.dp)) else Text("Generate AI Vector Draft") }

                        Text(
                            "No procedural placeholder artwork is generated. AI output remains an editable vector draft and must pass visual artwork and frame-consistency review before it is treated as finished animation. Use Full Studio for genuine drawing, editing and playback.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            enabled = !isImportingToStudio && activeProject.frames.isNotEmpty(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                isImportingToStudio = true
                                studioImportProgress = 0
                                val projectToImport = activeProject
                                val audioToImport = pendingAudioImports
                                val targetStage = StageDimensions(selectedStage.widthPx, selectedStage.heightPx)
                                scope.launch {
                                    val result = runCatching {
                                        KinetiFrameProjectImporter.importProject(context, projectToImport, audioToImport, targetStage) { completed, total ->
                                            if (completed % 10 == 0 || completed == total) {
                                                scope.launch { studioImportProgress = completed }
                                            }
                                        }
                                    }
                                    isImportingToStudio = false
                                    result.onSuccess {
                                        pendingAudioImports = emptyList()
                                        val audioSuffix = if (audioToImport.isNotEmpty()) " with ${audioToImport.size} music/SFX clips" else ""
                                        Toast.makeText(
                                            context,
                                            "Imported ${projectToImport.frames.size} frames$audioSuffix into Full Studio.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        context.startActivity(
                                            android.content.Intent(context, com.donnclab.kinetiframe.MainActivity::class.java)
                                        )
                                    }.onFailure { error ->
                                        Toast.makeText(
                                            context,
                                            error.message ?: "Could not import animation.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        ) {
                            if (isImportingToStudio) {
                                CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                Text(" Importing $studioImportProgress/${activeProject.frames.size} frames")
                            } else {
                                Text(if (pendingAudioImports.isNotEmpty()) "Send Animation + ${pendingAudioImports.size} Audio Clips to Full Studio" else "Send Generated Animation to Full Studio")
                            }
                        }

                        Text("AI Model Backend", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            AiModelProvider.entries.forEach { provider ->
                                FilterChip(
                                    selected = selectedProvider == provider,
                                    onClick = { selectedProvider = provider; modelName = provider.defaultModel },
                                    label = { Text(provider.displayName) }
                                )
                            }
                        }
                        OutlinedTextField(
                            value = apiKeyOrUrl, onValueChange = { apiKeyOrUrl = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (selectedProvider == AiModelProvider.LOCAL_OLLAMA) "PC Ollama URL" else "${selectedProvider.displayName} API Key") }
                        )
                        OutlinedTextField(value = modelName, onValueChange = { modelName = it }, label = { Text("Model Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }

                    1 -> {
                        Text("Premade Character & Object Bank", style = MaterialTheme.typography.titleLarge)
                        Text("Saved characters stay locked in memory so you can reuse them by name in any script or copy them across frames.", style = MaterialTheme.typography.bodySmall)

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Saved Premade Characters (${savedChars.size})", style = MaterialTheme.typography.titleMedium)
                                savedChars.forEach { c ->
                                    Text("• ${c.id} (${if (c.isFemale) "F" else "M"}, ${c.hairStyle}, ${c.outfitStyle}${if (c.hasCape) ", Cape" else ""})", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Create & Save Premade Character", style = MaterialTheme.typography.titleMedium)
                                OutlinedTextField(value = newCharName, onValueChange = { newCharName = it }, label = { Text("Character Name (e.g. ryu)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    FilterChip(selected = !newCharFemale, onClick = { newCharFemale = false }, label = { Text("Male") })
                                    FilterChip(selected = newCharFemale, onClick = { newCharFemale = true }, label = { Text("Female") })
                                    FilterChip(selected = newCharCape, onClick = { newCharCape = !newCharCape }, label = { Text("Cape") })
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    HairStyle.entries.forEach { h ->
                                        FilterChip(selected = newCharHair == h, onClick = { newCharHair = h }, label = { Text(h.name) })
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    OutfitStyle.entries.forEach { o ->
                                        FilterChip(selected = newCharOutfit == o, onClick = { newCharOutfit = o }, label = { Text(o.name) })
                                    }
                                }
                                Button(
                                    enabled = newCharName.isNotBlank(),
                                    onClick = {
                                        val sheet = CharacterSheet(
                                            id = newCharName.trim().lowercase(), isFemale = newCharFemale,
                                            hairStyle = newCharHair, outfitStyle = newCharOutfit,
                                            eyeStyle = if (newCharFemale) EyeStyle.LARGE else EyeStyle.STANDARD, hasCape = newCharCape
                                        )
                                        AssetBank.saveCharacter(context, sheet)
                                        savedChars = AssetBank.getAllCharacters()
                                        newCharName = ""
                                        Toast.makeText(context, "Saved premade character '${sheet.id}'", Toast.LENGTH_SHORT).show()
                                    }
                                ) { Text("Save Character to Bank") }
                            }
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Custom Premade Vector Stamps (${savedStamps.size})", style = MaterialTheme.typography.titleMedium)
                                savedStamps.forEach { s -> Text("• ${s.name} (keyword: '${s.id}', ${s.strokes.size} strokes)", style = MaterialTheme.typography.bodySmall) }
                                OutlinedTextField(value = stampNameInput, onValueChange = { stampNameInput = it }, label = { Text("Stamp Keyword Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedButton(onClick = { stampPicker.launch(arrayOf("image/svg+xml", "application/json", "*/*")) }) {
                                    Text("Import SVG / JSON as Reusable Stamp")
                                }
                            }
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Trained Built-In Object Catalog", style = MaterialTheme.typography.titleMedium)
                                Text(ObjectCatalog.supportedKeywords.joinToString(", ") + ", atom, dna, solar, cell, rocket, car, bird", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    3 -> {
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Background Music & Sound Effects", style = MaterialTheme.typography.titleLarge)
                                Text(
                                    "Import your own audio files and place them on editable Full Studio timeline lanes. Sflip does not generate speech or automatic narration.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = selectedAudioKind == AudioTrackKind.BACKGROUND_MUSIC,
                                        onClick = { selectedAudioKind = AudioTrackKind.BACKGROUND_MUSIC },
                                        label = { Text("Background Music") }
                                    )
                                    FilterChip(
                                        selected = selectedAudioKind == AudioTrackKind.SOUND_EFFECT,
                                        onClick = { selectedAudioKind = AudioTrackKind.SOUND_EFFECT },
                                        label = { Text("Sound Effect") }
                                    )
                                }
                                if (selectedAudioKind == AudioTrackKind.SOUND_EFFECT) {
                                    Text("Choose an effects lane. Use separate lanes for effects that overlap.")
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        (1..5).forEach { lane ->
                                            FilterChip(
                                                selected = selectedSoundEffectTrack == lane,
                                                onClick = { selectedSoundEffectTrack = lane },
                                                label = { Text("Lane ${lane + 1}") }
                                            )
                                        }
                                    }
                                } else {
                                    Text("Background music is placed on audio lane 1.")
                                }
                                OutlinedTextField(
                                    value = audioStartFrameText,
                                    onValueChange = { value -> if (value.all(Char::isDigit)) audioStartFrameText = value },
                                    label = { Text("Start at animation frame") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = audioSourceText,
                                    onValueChange = { audioSourceText = it },
                                    label = { Text("Source / Creator") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = audioLicenseText,
                                    onValueChange = { audioLicenseText = it },
                                    label = { Text("Licence / Rights") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = audioAttributionText,
                                    onValueChange = { audioAttributionText = it },
                                    label = { Text("Attribution (optional)") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedButton(
                                    enabled = !isImportingToStudio && audioStartFrameText.toIntOrNull() != null && audioSourceText.isNotBlank() && audioLicenseText.isNotBlank(),
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { audioPicker.launch(arrayOf("audio/*")) }
                                ) {
                                    Text(if (selectedAudioKind == AudioTrackKind.BACKGROUND_MUSIC) "Import Background Music" else "Import Sound Effect")
                                }
                                Text(
                                    "Audio files stay separate from animation artwork. Music and effects are copied into the new project and remain editable in Full Studio.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (pendingAudioImports.isNotEmpty()) {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Queued Audio (${pendingAudioImports.size})", style = MaterialTheme.typography.titleMedium)
                                    pendingAudioImports.forEachIndexed { index, item ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(item.displayName, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    "${item.kind.displayName} • lane ${item.trackIndex + 1} • frame ${item.startFrame} • ${item.license}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            OutlinedButton(onClick = {
                                                pendingAudioImports = pendingAudioImports.filterIndexed { i, _ -> i != index }
                                            }) { Text("Remove") }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    2 -> {
                        FlipaClipInventoryCard(
                            snapshot = uiSnapshot,
                            accessibilityEnabled = hasAccessibility,
                            screenshot = uiScreenshot,
                            screenshotCapturedAtEpochMs = screenshotCapturedAt,
                            visualTextDetections = visualTextDetections,
                            visualUiProfile = visualUiProfile,
                            onRefresh = {
                                uiSnapshot = AutoDrawAccessibilityService.instance?.refreshUiCatalog()
                                    ?: AutoDrawAccessibilityService.latestUiSnapshot
                                uiScreenshot = AutoDrawAccessibilityService.latestFlipaClipScreenshot
                                screenshotCapturedAt = AutoDrawAccessibilityService.latestScreenshotCapturedAtEpochMs
                                visualTextDetections = AutoDrawAccessibilityService.latestVisualTextDetections
                                visualUiProfile = AutoDrawAccessibilityService.latestVisualUiProfile
                            }
                        )

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("1. Android Permissions", style = MaterialTheme.typography.titleMedium)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Overlay: ${if (hasOverlayPerm) "Granted" else "Missing"}")
                                    OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }) { Text("Grant") }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Accessibility: ${if (hasAccessibility) "Enabled" else "Off"}")
                                    OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Enable") }
                                }
                            }
                        }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("2. Frame Copy/Paste & Reuse Mode", style = MaterialTheme.typography.titleMedium)
                                Text("Copy Whole Frame copies your premade character + BG entirely into the next frame via Copy -> + -> Paste.", style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                    listOf(
                                        BackgroundMode.SMART_AUTO to "Smart Auto",
                                        BackgroundMode.COPY_PASTE_LAYER to "Copy BG",
                                        BackgroundMode.COPY_PASTE_ENTIRE_FRAME to "Copy Whole Frame",
                                        BackgroundMode.FIRST_FRAME_ONLY to "Frame 1 Only",
                                        BackgroundMode.EVERY_FRAME to "Redraw All"
                                    ).forEach { (mode, label) ->
                                        FilterChip(selected = bgMode == mode, onClick = { bgMode = mode; syncConfig() }, label = { Text(label) })
                                    }
                                }

                                val maxFrame = (activeProject.frames.size - 1).coerceAtLeast(0).toFloat()
                                Text("Resume / Start from Frame: ${startFromFrame.roundToInt() + 1} / ${activeProject.frames.size}")
                                if (maxFrame > 0f) {
                                    Slider(value = startFromFrame.coerceIn(0f, maxFrame), onValueChange = { startFromFrame = it; syncConfig() }, valueRange = 0f..maxFrame)
                                }
                                OutlinedTextField(
                                    value = startFromCelText,
                                    onValueChange = { value ->
                                        if (value.isEmpty() || value.toIntOrNull()?.let { it > 0 } == true) {
                                            startFromCelText = value
                                            syncConfig()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Start from Cel (optional, 1-based)") },
                                    placeholder = { Text("Leave blank to keep current cel") },
                                    supportingText = {
                                        Text("Requires one live clickable cel; the selected frame must remain unchanged.")
                                    },
                                    singleLine = true
                                )

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) { Text("Use 2 Layers (BG=L1, FG=L2)"); Text("Automatically adds Layer 2 and separates BG & FG", style = MaterialTheme.typography.bodySmall) }
                                    Switch(checked = enableTwoLayerMode, onCheckedChange = { enableTwoLayerMode = it; syncConfig() })
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) { Text("Optional Bucket Fill"); Text("Off by default — brush strokes paint inside detected closed contours", style = MaterialTheme.typography.bodySmall) }
                                    Switch(checked = enableBucketFill, onCheckedChange = { enableBucketFill = it; syncConfig() })
                                }

                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) { Text("Auto-select Brush Colors"); Text("Selects exact named semantic swatches for linework and material roles such as skin, hair, fabric, shadow, metal, water and foliage", style = MaterialTheme.typography.bodySmall) }
                                    Switch(checked = enableAutoColorSwitch, onCheckedChange = { enableAutoColorSwitch = it; syncConfig() })
                                }

                                Text("Optional lasso-selection transforms", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Create a lasso selection in FlipaClip before starting automation. Sflip will use only one exact, enabled Transform action control and require a before/after canvas pixel change. Selection movement is disabled until drag calibration is available.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilterChip(
                                        selected = FlipaClipTransformAction.FLIP_HORIZONTAL in transformActions,
                                        onClick = {
                                            transformActions = if (FlipaClipTransformAction.FLIP_HORIZONTAL in transformActions)
                                                transformActions - FlipaClipTransformAction.FLIP_HORIZONTAL
                                            else transformActions + FlipaClipTransformAction.FLIP_HORIZONTAL
                                            syncConfig()
                                        },
                                        label = { Text("Flip horizontal") }
                                    )
                                    FilterChip(
                                        selected = FlipaClipTransformAction.FLIP_VERTICAL in transformActions,
                                        onClick = {
                                            transformActions = if (FlipaClipTransformAction.FLIP_VERTICAL in transformActions)
                                                transformActions - FlipaClipTransformAction.FLIP_VERTICAL
                                            else transformActions + FlipaClipTransformAction.FLIP_VERTICAL
                                            syncConfig()
                                        },
                                        label = { Text("Flip vertical") }
                                    )
                                }
                                FilterChip(
                                    selected = FlipaClipTransformAction.DELETE_SELECTION in transformActions,
                                    onClick = {
                                        transformActions = if (FlipaClipTransformAction.DELETE_SELECTION in transformActions)
                                            transformActions - FlipaClipTransformAction.DELETE_SELECTION
                                        else transformActions + FlipaClipTransformAction.DELETE_SELECTION
                                        syncConfig()
                                    },
                                    label = { Text("Delete selected area") }
                                )
                                Text("Delay after '+' Next Frame tap: ${nextFrameDelayMs.roundToInt()} ms")
                                Slider(value = nextFrameDelayMs, onValueChange = { nextFrameDelayMs = it; syncConfig() }, valueRange = 150f..700f)

                                Text("Drawing speed multiplier: ${"%.1f".format(speedScale)}x")
                                Slider(value = speedScale, onValueChange = { speedScale = it; syncConfig() }, valueRange = 0.5f..2.0f)

                                Text("Optional FlipaClip tool settings", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Enter the visible option label exactly as FlipaClip shows it. Sflip opens that tool's settings, selects the matching live control, then taps the same tool again to close the panel. Leave blank to keep the current tool settings unchanged.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                OutlinedTextField(
                                    value = brushOptionLabel,
                                    onValueChange = { brushOptionLabel = it; syncConfig() },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Brush option label") },
                                    placeholder = { Text("e.g. Size, Opacity") },
                                    singleLine = true
                                )
                                Text("Optional numeric Brush properties", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Values are accepted only when the live FlipaClip Brush panel exposes a unique matching slider and confirms the requested value. Leave blank to preserve the current setting.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                OutlinedTextField(
                                    value = brushStabilizerText,
                                    onValueChange = { brushStabilizerText = it; syncConfig() },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Brush stabilizer") },
                                    placeholder = { Text("Optional numeric value") },
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = brushThicknessText,
                                    onValueChange = { brushThicknessText = it; syncConfig() },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Brush thickness / size") },
                                    placeholder = { Text("Optional numeric value") },
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = brushOpacityText,
                                    onValueChange = { brushOpacityText = it; syncConfig() },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Brush opacity") },
                                    placeholder = { Text("Optional numeric value") },
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = eraserOptionLabel,
                                    onValueChange = { eraserOptionLabel = it; syncConfig() },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Eraser option label") },
                                    placeholder = { Text("Exact visible Eraser option, if needed") },
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = bucketOptionLabel,
                                    onValueChange = { bucketOptionLabel = it; syncConfig() },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Bucket option label") },
                                    placeholder = { Text("Optional bucket setting") },
                                    singleLine = true
                                )
                                if (enableBucketFill) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Set numeric Bucket threshold")
                                            Text(
                                                "Uses only a live 0–100 accessibility slider. Uncalibrated press-and-hold drags are never attempted.",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        Switch(
                                            checked = useBucketThreshold,
                                            onCheckedChange = { useBucketThreshold = it; syncConfig() }
                                        )
                                    }
                                    if (useBucketThreshold) {
                                        Text("Bucket threshold: ${bucketThresholdPercent.roundToInt()}%")
                                        Slider(
                                            value = bucketThresholdPercent,
                                            onValueChange = { bucketThresholdPercent = it; syncConfig() },
                                            valueRange = 0f..100f,
                                            steps = 99
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                enabled = hasOverlayPerm,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                onClick = {
                    val intent = Intent(context, OverlayService::class.java)
                    if (overlayActive) { context.stopService(intent); overlayActive = false }
                    else { context.startForegroundService(intent); overlayActive = true }
                }
            ) { Text(if (overlayActive) "Stop FlipaClip Overlay" else "Launch FlipaClip Overlay") }
        }
    }
}


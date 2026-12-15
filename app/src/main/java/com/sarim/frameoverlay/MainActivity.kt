package com.sarim.frameoverlay

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Collections
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.donnclab.kinetiframe.core.document.StageDimensions
import com.sarim.frameoverlay.generation.StoryBackdropPainter
import com.sarim.frameoverlay.model.AiModelProvider
import com.sarim.frameoverlay.SflipDiagnostics
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.CharacterSheet
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.EyeStyle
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
import com.sarim.frameoverlay.parser.LocalModelStageException
import com.sarim.frameoverlay.parser.LocalScriptBrain
import com.sarim.frameoverlay.parser.NativeScriptDrawingCompiler
import com.sarim.frameoverlay.parser.DeterministicSceneCardFallback
import com.sarim.frameoverlay.parser.GeneratedAnimationVerifier
import com.sarim.frameoverlay.parser.RedBallBouncePlanFactory
import com.sarim.frameoverlay.parser.LoadedAnimationDocument
import com.sarim.frameoverlay.parser.ImageToStrokesConverter
import com.sarim.frameoverlay.parser.ObjectCatalog
import com.sarim.frameoverlay.parser.ProductionPlanArtworkMaterializer
import com.sarim.frameoverlay.parser.ScriptCoreferenceResolver
import com.sarim.frameoverlay.parser.ScriptSceneGenerator
import com.sarim.frameoverlay.parser.StoryboardPreviewFrame
import com.sarim.frameoverlay.parser.StoryboardPreviewGenerator
import com.sarim.frameoverlay.pipeline.AutomaticFrameScheduler
import com.sarim.frameoverlay.pipeline.ContinuityQualityReport
import com.sarim.frameoverlay.pipeline.NativeAnimationPipelineRunner
import com.sarim.frameoverlay.pipeline.TimingCadence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val resumeSyncTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SflipDiagnostics.install(this)
        SflipDiagnostics.log("app", "activity_created", mapOf("activity" to "MainActivity"))
        AssetBank.init(this)
        window.statusBarColor = android.graphics.Color.rgb(9, 12, 22)
        window.navigationBarColor = android.graphics.Color.rgb(9, 12, 22)
        androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        setContent {
            SflipTheme {
                MainAppScreen(resumeSyncTick = resumeSyncTick.intValue)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeSyncTick.intValue++
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        LocalScriptBrain.onTrimMemory(level)
    }
}

@Composable
private fun MainAppScreen(resumeSyncTick: Int = 0) {
    val context = LocalContext.current
        val scope = rememberCoroutineScope()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    var activeProject by remember { mutableStateOf(FrameLoader.currentProject) }
    var activeProductionPlan by remember { mutableStateOf(FrameLoader.currentProductionPlan) }

    var scriptText by rememberSaveable { mutableStateOf(ScriptSceneGenerator.DEFAULT_SCRIPT) }
    var localScriptModelFile by remember { mutableStateOf(File(context.filesDir, "models/script-brain.litertlm").takeIf { it.isFile }) }
    var localModelDisplayName by rememberSaveable { mutableStateOf<String?>(null) }
    var isLocalModelLoaded by remember { mutableStateOf(LocalScriptBrain.isLoaded()) }
    LaunchedEffect(resumeSyncTick) {
        isLocalModelLoaded = LocalScriptBrain.isLoaded()
    }
    var preferFastDeterministicRoute by remember { mutableStateOf(false) }
    var lastPipelineTimingSummary by rememberSaveable { mutableStateOf<String?>(null) }
    var activePipelineStepLabel by remember { mutableStateOf<String?>(null) }
    var animateOnTwos by rememberSaveable { mutableStateOf(false) }
    var includeContactShadows by rememberSaveable { mutableStateOf(true) }
    var storyboardPreviewFrames by remember { mutableStateOf<List<StoryboardPreviewFrame>>(emptyList()) }
    var previewedProject by remember { mutableStateOf<AnimationProject?>(null) }
    var previewRouteLabel by remember { mutableStateOf<String?>(null) }
    var benchmarkSummary by rememberSaveable { mutableStateOf<String?>(null) }
    var isRunningBenchmark by remember { mutableStateOf(false) }
    DisposableEffect(storyboardPreviewFrames) {
        onDispose {
            storyboardPreviewFrames.forEach { frame ->
                if (!frame.bitmap.isRecycled) frame.bitmap.recycle()
            }
        }
    }
    var pendingFallbackScript by remember { mutableStateOf<String?>(null) }
    var pendingFallbackFailureStage by remember { mutableStateOf<String?>(null) }
    var pendingFallbackFailureReason by remember { mutableStateOf<String?>(null) }
    var isLoadingLocalModel by remember { mutableStateOf(false) }
    var localTaskJob: Job? by remember { mutableStateOf(null) }
    var localScriptBrainStatus by rememberSaveable { mutableStateOf(if (localScriptModelFile != null) "Local model file found; tap Test Local Model or Draw to initialize." else "No on-device script model selected.") }
    var pendingAudioImports by remember { mutableStateOf<List<AudioTrackImport>>(emptyList()) }
    var selectedAudioKind by remember { mutableStateOf(AudioTrackKind.BACKGROUND_MUSIC) }
    var selectedSoundEffectTrack by remember { mutableIntStateOf(1) }
    var audioStartFrameText by remember { mutableStateOf("0") }
    var audioSourceText by remember { mutableStateOf("User-provided") }
    var audioLicenseText by remember { mutableStateOf("Unverified") }
    var audioAttributionText by remember { mutableStateOf("") }
    val stagePresets = remember {
        listOf(
            "Landscape 16:9" to AnimationStage(1920, 1080),
            "Portrait 9:16" to AnimationStage(1080, 1920),
            "Square 1:1" to AnimationStage(1080, 1080),
        )
    }
    var fps by rememberSaveable { mutableIntStateOf(24) }
    var stageWidthPx by rememberSaveable { mutableIntStateOf(1920) }
    var stageHeightPx by rememberSaveable { mutableIntStateOf(1080) }
    val selectedStage = AnimationStage(stageWidthPx, stageHeightPx)
    var defaultDurationSec by rememberSaveable { mutableFloatStateOf(1.0f) }

    var selectedProvider by remember { mutableStateOf(AiModelProvider.GEMINI) }
    var apiKeyOrUrl by remember { mutableStateOf("") }
    var showApiKey by remember { mutableStateOf(false) }
    var modelName by remember { mutableStateOf(AiModelProvider.GEMINI.defaultModel) }
    var isGeneratingAi by remember { mutableStateOf(false) }
    var isGeneratingLocalDrawing by remember { mutableStateOf(false) }
    var isGeneratingPlan by remember { mutableStateOf(false) }
    var isImportingToStudio by remember { mutableStateOf(false) }
    var studioImportProgress by remember { mutableIntStateOf(0) }
    var isImportingPlanToStudio by remember { mutableStateOf(false) }
    var planImportProgress by remember { mutableIntStateOf(0) }
        var selectedCadence by remember { mutableStateOf(TimingCadence.TWOS) }
    var isRunningNativePipeline by remember { mutableStateOf(false) }
    var latestContinuityReport by remember { mutableStateOf<ContinuityQualityReport?>(null) }
    var pendingCelForPad by remember { mutableStateOf<AnimationCelPlan?>(null) }
    var pendingCelIdForImageImport by remember { mutableStateOf<String?>(null) }

    // Premade Asset Bank UI state
    var savedChars by remember { mutableStateOf(AssetBank.getAllCharacters()) }
    var savedStamps by remember { mutableStateOf(AssetBank.getAllStamps()) }
    var newCharName by remember { mutableStateOf("") }
    var newCharFemale by remember { mutableStateOf(false) }
    var newCharHair by remember { mutableStateOf(HairStyle.SPIKY_BANGS) }
    var newCharOutfit by remember { mutableStateOf(OutfitStyle.HOODIE) }
    var newCharCape by remember { mutableStateOf(false) }
    var stampNameInput by remember { mutableStateOf("my_stamp") }

    

    

    val diagnosticsExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            scope.launch {
                val exported = withContext(Dispatchers.IO) { SflipDiagnostics.exportTo(context, uri) }
                Toast.makeText(context, if (exported) "Diagnostic log exported." else "Could not export diagnostic log.", Toast.LENGTH_LONG).show()
            }
        }
    }

    val localScriptModelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                isLoadingLocalModel = true
                localScriptBrainStatus = "Copying local model file..."
                val result = runCatching {
                    withContext(Dispatchers.IO) {
                        val displayName = context.contentResolver.query(
                            uri,
                            arrayOf(OpenableColumns.DISPLAY_NAME),
                            null,
                            null,
                            null,
                        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                        require(displayName?.endsWith(".litertlm", ignoreCase = true) == true) {
                            "Choose a LiteRT-LM model file with the .litertlm extension."
                        }
                        val directory = File(context.filesDir, "models").apply { mkdirs() }
                        val temporary = File(directory, "script-brain.tmp")
                        val destination = File(directory, LocalScriptBrain.slotName(displayName))
                        val backup = File(directory, destination.name + ".previous")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            temporary.outputStream().use { output -> input.copyTo(output) }
                        } ?: error("Could not read the selected model file.")

                        if (!destination.exists() && backup.exists()) backup.renameTo(destination)
                        if (backup.exists()) backup.delete()
                        val hadPrevious = destination.exists()
                        if (hadPrevious) check(destination.renameTo(backup)) {
                            "Could not safely preserve the previous local model."
                        }
                        if (!temporary.renameTo(destination)) {
                            if (hadPrevious) backup.renameTo(destination)
                            error("Could not move the model into Sflip's private model folder.")
                        }
                        try {
                            LocalScriptBrain.validateModelFile(destination)
                        } catch (error: Throwable) {
                            destination.delete()
                            if (hadPrevious) backup.renameTo(destination)
                            throw error
                        }
                        if (backup.exists()) backup.delete()
                        destination to displayName
                    }
                }
                isLoadingLocalModel = false
                result.onSuccess { (modelFile, pickedDisplayName) ->
                    val profile = LocalScriptBrain.inspectModelFile(modelFile, pickedDisplayName)
                    if (LocalScriptBrain.isLoaded()) {
                        runCatching { LocalScriptBrain.release() }
                        isLocalModelLoaded = false
                    }
                    SflipDiagnostics.log(
                        "model",
                        "file_selected",
                        mapOf(
                            "fileName" to modelFile.name,
                            "displayName" to pickedDisplayName,
                            "fileBytes" to modelFile.length(),
                            "profile" to profile.quantizationLabel,
                            "compatibility" to profile.compatibility.name,
                        ),
                    )
                    localScriptModelFile = modelFile
                    localModelDisplayName = pickedDisplayName
                    localScriptBrainStatus = "${profile.familyLabel} (${"%.1f".format(profile.sizeMegabytes)} MiB) — ${profile.guidance}"
                    Toast.makeText(context, "Selected ${profile.familyLabel}.", Toast.LENGTH_LONG).show()
                }.onFailure { error ->
                    SflipDiagnostics.log("model", "file_selection_failed", error = error)
                    localScriptBrainStatus = error.message ?: "Could not load the local script model."
                    Toast.makeText(context, localScriptBrainStatus, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            FrameLoader.loadDocumentFromUri(context, uri).onSuccess { doc ->
                when (doc) {
                    is LoadedAnimationDocument.VectorProject -> {
                        activeProject = doc.project; savedChars = AssetBank.getAllCharacters(); savedStamps = AssetBank.getAllStamps()
                        Toast.makeText(context, "Loaded ${doc.project.name} (${doc.project.frames.size}f)", Toast.LENGTH_SHORT).show()
                    }
                    is LoadedAnimationDocument.ProductionPlan -> {
                        activeProductionPlan = doc.plan
                        fps = doc.plan.fps.coerceIn(1, 30)
                        stageWidthPx = doc.plan.stage.widthPx
                        stageHeightPx = doc.plan.stage.heightPx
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
                activeProject = proj; savedStamps = AssetBank.getAllStamps()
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
        contentColor = MaterialTheme.colorScheme.onBackground,
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xF0171D2B),
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 8.dp,
            ) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    enabled = canNavigateAway,
                    icon = { Icon(Icons.Default.AutoAwesome, contentDescription = "Create") },
                    label = { Text("Create") },
                    colors = navColors,
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    enabled = canNavigateAway,
                    icon = { Icon(Icons.Default.Collections, contentDescription = "Assets") },
                    label = { Text("Assets") },
                    colors = navColors,
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    enabled = canNavigateAway,
                    icon = { Icon(Icons.Default.GraphicEq, contentDescription = "Audio") },
                    label = { Text("Audio") },
                    colors = navColors,
                )
                NavigationBarItem(
                    selected = false,
                    onClick = {
                        context.startActivity(Intent(context, com.donnclab.kinetiframe.MainActivity::class.java))
                    },
                    enabled = canNavigateAway,
                    icon = { Icon(Icons.Default.Brush, contentDescription = "Full editor") },
                    label = { Text("Editor") },
                    colors = navColors,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier.fillMaxSize()
                .background(SflipBackdrop)
                .padding(innerPadding)
        ) {
            SflipGlassSurface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                shape = RoundedCornerShape(24.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier.size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text("Sflip", style = MaterialTheme.typography.titleLarge)
                        Text(
                            when (selectedTab) {
                                1 -> "Your characters, props and reusable artwork"
                                2 -> "Music and sound effects for your animation"
                                else -> "Create scenes and build your next 2D animation"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text("2D", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (selectedTab) {
                    0 -> {
                        Text("Create an animation", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Start with a scene script, choose your stage, then review the editable production plan before opening the full editor.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("On-device script understanding", style = MaterialTheme.typography.titleSmall)
                                Text(localScriptBrainStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(
                                    enabled = !isLoadingLocalModel && !isGeneratingLocalDrawing && !isImportingToStudio,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = { localScriptModelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                                ) {
                                    if (isLoadingLocalModel) CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                    else Text(if (localScriptModelFile == null) "Choose local .litertlm model" else "Replace local script model")
                                }

                                OutlinedButton(
                                    enabled = localScriptModelFile != null && !isLoadingLocalModel && !isGeneratingLocalDrawing && !isImportingToStudio,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        val modelFile = localScriptModelFile
                                        if (modelFile == null) {
                                            localScriptBrainStatus = "Choose a local .litertlm model file first."
                                        } else {
                                            isLoadingLocalModel = true
                                            localScriptBrainStatus = "Initializing the local model on the phone..."
                                            localTaskJob = scope.launch {
                                                try {
                                                    LocalScriptBrain.loadModel(context, modelFile, localModelDisplayName)
                                                    isLocalModelLoaded = LocalScriptBrain.isLoaded()
                                                    localScriptBrainStatus = "Model initialized. Running a short local inference check..."
                                                    localScriptBrainStatus = LocalScriptBrain.testLoadedModel()
                                                    Toast.makeText(context, localScriptBrainStatus, Toast.LENGTH_LONG).show()
                                                } catch (cancelled: CancellationException) {
                                                    SflipDiagnostics.log("model", "self_test_cancelled")
                                                    localScriptBrainStatus = "Local model test cancelled."
                                                } catch (error: Throwable) {
                                                    SflipDiagnostics.log("model", "self_test_failed", error = error)
                                                    localScriptBrainStatus = error.message ?: "Local model test failed."
                                                    Toast.makeText(context, localScriptBrainStatus, Toast.LENGTH_LONG).show()
                                                } finally {
                                                    isLocalModelLoaded = LocalScriptBrain.isLoaded()
                                                    isLoadingLocalModel = false
                                                    localTaskJob = null
                                                }
                                            }
                                        }
                                    },
                                ) {
                                    if (isLoadingLocalModel) CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                    else Text("Test Local Model")
                                }
                                if (localTaskJob != null && isLoadingLocalModel) {
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = { localTaskJob?.cancel() },
                                    ) { Text("Cancel Model Test") }
                                }
                                if (isLocalModelLoaded && !isLoadingLocalModel && !isGeneratingLocalDrawing && !isImportingToStudio) {
                                    OutlinedButton(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            scope.launch {
                                                runCatching { LocalScriptBrain.release() }
                                                isLocalModelLoaded = LocalScriptBrain.isLoaded()
                                                localScriptBrainStatus = "Local model unloaded from RAM. It will reload on your next model run."
                                            }
                                        },
                                    ) { Text("Unload Model from RAM") }
                                }
                                val detectedProfile = remember(localScriptModelFile, localScriptModelFile?.length(), localModelDisplayName) {
                                    localScriptModelFile?.let { LocalScriptBrain.inspectModelFile(it, localModelDisplayName) }
                                }
                                if (detectedProfile != null) {
                                    val residencyLabel = if (isLocalModelLoaded) "Warm in RAM" else "Cold (on disk)"
                                    val modelStageLabel = LocalScriptBrain.statusSnapshot().stage.name
                                    Text(
                                        "Detected bundle: ${detectedProfile.familyLabel} • ${"%.1f".format(detectedProfile.sizeMegabytes)} MiB • " +
                                            "Runtime: ${detectedProfile.requiredRuntime} (pinned ${LocalScriptBrain.PINNED_LITERTLM_RUNTIME}) • $residencyLabel • Stage: $modelStageLabel",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "Bypass selected model and use fast local parser",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Switch(
                                        checked = preferFastDeterministicRoute,
                                        onCheckedChange = { preferFastDeterministicRoute = it },
                                        enabled = !isGeneratingLocalDrawing && !isImportingToStudio,
                                    )
                                }
                                Text("This build uses LiteRT-LM 0.20.1. The Qwen3.5-0.8B mixed48_h1024 profile (about 487 MB) meets the runtime version requirement (0.20.0+), but its CPU inference may be slow on this phone; a successful load or compatibility check does not guarantee that the self-test or full script will finish quickly. Models available here are text-only and cannot analyse reference images. Selecting a model uses model-backed planning by default. Turn on “Bypass selected model” only when you intentionally want the supported fast deterministic parser.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("Diagnostics are stored privately on this phone. Export the log after a failed attempt and share the .txt file for troubleshooting. Model output and technical errors are included. Your script is not logged directly, but the model may echo parts of it in its response; review the export before sharing. API credentials are redacted. Current log: ${SflipDiagnostics.logFileBytes(context)} bytes.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = localScriptModelFile != null && !isLoadingLocalModel && !isGeneratingLocalDrawing && !isImportingToStudio && !isRunningBenchmark,
                                    onClick = {
                                        val modelFile = localScriptModelFile ?: return@OutlinedButton
                                        isRunningBenchmark = true
                                        benchmarkSummary = "Running 3-script on-device benchmark..."
                                        localTaskJob = scope.launch {
                                            try {
                                                LocalScriptBrain.loadModel(context, modelFile, localModelDisplayName)
                                                isLocalModelLoaded = LocalScriptBrain.isLoaded()
                                                val cases = LocalScriptBrain.benchmarkSuite()
                                                var passedCount = 0
                                                val lines = mutableListOf<String>()
                                                val stageSpec = AnimationStage(selectedStage.widthPx, selectedStage.heightPx)
                                                for ((idx, testCase) in cases.withIndex()) {
                                                    benchmarkSummary = "Benchmark ${idx + 1}/${cases.size}: ${testCase.label}..."
                                                    val startMs = android.os.SystemClock.elapsedRealtime()
                                                    val outcome = runCatching {
                                                        val plan = LocalScriptBrain.interpretSceneCardToPlan(
                                                            script = testCase.script,
                                                            fps = fps,
                                                            stage = stageSpec,
                                                            defaultDurationSec = testCase.durationSec,
                                                        )
                                                        val proj = withContext(Dispatchers.Default) {
                                                            NativeScriptDrawingCompiler.compile(
                                                                plan = plan,
                                                                animateOnTwos = animateOnTwos,
                                                                includeContactShadows = includeContactShadows,
                                                            )
                                                        }
                                                        val vecQa = GeneratedAnimationVerifier.verify(plan, proj, testCase.script)
                                                        vecQa.passed
                                                    }
                                                    val elapsedSec = (android.os.SystemClock.elapsedRealtime() - startMs) / 1000.0
                                                    val passed = outcome.getOrDefault(false)
                                                    if (passed) passedCount++
                                                    val statusLabel = if (passed) "PASS" else "FAIL"
                                                    lines += "${testCase.label}: $statusLabel (${"%.1f".format(elapsedSec)}s)"
                                                    SflipDiagnostics.log(
                                                        "benchmark",
                                                        "case_finished",
                                                        mapOf("id" to testCase.id, "passed" to passed, "elapsedSec" to "%.2f".format(elapsedSec)),
                                                        outcome.exceptionOrNull(),
                                                    )
                                                }
                                                benchmarkSummary = "Benchmark $passedCount/${cases.size} passed • " + lines.joinToString(" | ")
                                            } catch (cancelled: CancellationException) {
                                                benchmarkSummary = "Model benchmark cancelled."
                                            } catch (error: Throwable) {
                                                benchmarkSummary = "Benchmark stopped: ${error.message ?: "error"}"
                                            } finally {
                                                isLocalModelLoaded = LocalScriptBrain.isLoaded()
                                                isRunningBenchmark = false
                                                localTaskJob = null
                                            }
                                        }
                                    },
                                ) {
                                    if (isRunningBenchmark) CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                    else Text("Run 3-Script Model Benchmark")
                                }
                                benchmarkSummary?.let { summary ->
                                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { diagnosticsExportLauncher.launch("sflip-diagnostics-${System.currentTimeMillis()}.txt") }) {
                                    Text("Export Diagnostic Log")
                                }
                            }
                        }
                        StyleChooser()
                        TeachSflipCard()
                        PainterModelCard()

                        OutlinedTextField(
                            value = scriptText, onValueChange = { scriptText = it },
                            label = { Text("Write the complete animation script") },
                            minLines = 5, maxLines = 10, modifier = Modifier.fillMaxWidth()
                        )
                        val corefAnalysis = remember(scriptText) { ScriptCoreferenceResolver.analyze(scriptText) }
                        if (corefAnalysis.ambiguityWarnings.isNotEmpty()) {
                            Text(
                                "Script clarity hint: " + corefAnalysis.ambiguityWarnings.first(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        } else if (corefAnalysis.resolvedReferences.isNotEmpty()) {
                            val summaryLinks = corefAnalysis.resolvedReferences.take(3).joinToString(", ") { "'${it.token}' -> ${it.targetNoun}" }
                            Text(
                                "Resolved references: $summaryLinks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            "For reliable drawing, describe each scene in order. Name every subject and its visible shape, colour, size and starting position; describe the setting and ground; then list the action beats in order, including contact, squash/stretch, rebound, follow-through and final resting pose. State the duration or frame count and camera movement. Avoid vague phrases and unclear pronouns. Example: A small round red rubber ball starts high above a flat grey floor, falls straight down, visibly squashes on contact, rebounds once to a lower height, then settles motionless on the floor. Fixed camera, one continuous 2-second scene.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        Text(
                            "General script planning uses the selected local model for semantic understanding while Kotlin deterministically builds geometry and motion. Supported constructors cover primitives (circle, rectangle, rounded rectangle, triangle, ellipse, line, polygon) and simple stylized 2D objects (ball, box, human figure, animal, tree, vehicle, furniture, basic environment props). Complex scenes and camera moves are reported as unsupported instead of being replaced with placeholders. Without a model selected, simple single-subject scripts (including the red-ball and blue-box tests) run deterministically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            stagePresets.forEach { (label, preset) ->
                                FilterChip(
                                    selected = selectedStage == preset,
                                    onClick = {
                                        stageWidthPx = preset.widthPx
                                        stageHeightPx = preset.heightPx
                                    },
                                    label = { Text(label) }
                                )
                            }
                        }

                        Text("Default scene duration: ${"%.1f".format(defaultDurationSec)}s (${(defaultDurationSec * fps).roundToInt()} frames)")
                        Slider(value = defaultDurationSec, onValueChange = { defaultDurationSec = it }, valueRange = 0.5f..3.0f)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Animate on 2s (classic 2D cadence, ~50% fewer drawings)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = animateOnTwos,
                                onCheckedChange = { animateOnTwos = it },
                                enabled = !isGeneratingLocalDrawing && !isImportingToStudio,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Grounded contact shadows (separate editable layer)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = includeContactShadows,
                                onCheckedChange = { includeContactShadows = it },
                                enabled = !isGeneratingLocalDrawing && !isImportingToStudio,
                            )
                        }

                        fun runLocalAnimationPipeline(
                            sourceScript: String,
                            explicitUserApprovedFallback: Boolean,
                            previewOnly: Boolean = false,
                        ) {
                            isGeneratingLocalDrawing = true
                            isImportingToStudio = !previewOnly
                            studioImportProgress = 0
                            activePipelineStepLabel = "Starting pipeline..."
                            val audioToImport = pendingAudioImports
                            val targetStage = StageDimensions(selectedStage.widthPx, selectedStage.heightPx)
                            val selectedRoute = when {
                                explicitUserApprovedFallback -> "deterministic_user_approved_fallback"
                                preferFastDeterministicRoute || localScriptModelFile == null -> "deterministic_explicit"
                                else -> "local_model"
                            }
                            SflipDiagnostics.log(
                                "pipeline",
                                "started",
                                mapOf(
                                    "scriptChars" to sourceScript.length,
                                    "fps" to fps,
                                    "stageWidth" to selectedStage.widthPx,
                                    "stageHeight" to selectedStage.heightPx,
                                    "modelFile" to localScriptModelFile?.name,
                                    "modelBytes" to localScriptModelFile?.length(),
                                    "selectedRoute" to selectedRoute,
                                    "userApprovedFallback" to explicitUserApprovedFallback,
                                ),
                            )
                            localTaskJob = scope.launch {
                                var diagnosticStage = "scene_card"
                                val pipelineStartMs = android.os.SystemClock.elapsedRealtime()
                                var planElapsedMs = 0L
                                var compileElapsedMs = 0L
                                var verifyElapsedMs = 0L
                                var rasterVerifyElapsedMs = 0L
                                var importElapsedMs = 0L
                                var routeLabel = selectedRoute
                                try {
                                    val stageSpec = com.sarim.frameoverlay.model.AnimationStage(selectedStage.widthPx, selectedStage.heightPx)
                                    val planStartMs = android.os.SystemClock.elapsedRealtime()
                                    val useDeterministic = explicitUserApprovedFallback || preferFastDeterministicRoute || localScriptModelFile == null
                                    val redBallPlan = if (useDeterministic) {
                                        RedBallBouncePlanFactory.createIfSupported(
                                            script = sourceScript,
                                            fps = fps,
                                            stage = stageSpec,
                                            defaultDurationSec = defaultDurationSec,
                                        )
                                    } else null
                                    com.sarim.frameoverlay.parser.WordLessons.load(context)
                                    if (useDeterministic) {
                                        // Local AI word teacher: words the parser cannot draw get a body and real height from the laptop reader.
                                        activePipelineStepLabel = "Laptop AI reading the story's words..."
                                        keepScreenOnWhile(context) { StoryBackdropPainter.teachWords(context, sourceScript) }?.let { note ->
                                            SflipDiagnostics.log("pipeline", "words_taught", mapOf("note" to note))
                                            Toast.makeText(context, note, Toast.LENGTH_LONG).show()
                                        }
                                    }
                                    val deterministicPlan = if (useDeterministic) {
                                        redBallPlan ?: com.sarim.frameoverlay.parser.MultiSceneStoryPlanner.tryBuildPlan(
                                            script = sourceScript,
                                            fps = fps,
                                            stage = stageSpec,
                                            defaultDurationSec = defaultDurationSec,
                                        ) ?: DeterministicSceneCardFallback.tryBuildPlan(
                                            script = sourceScript,
                                            fps = fps,
                                            stage = stageSpec,
                                            defaultDurationSec = defaultDurationSec,
                                        )
                                    } else null
                                    com.sarim.frameoverlay.parser.WordLessons.save(context)
                                    val semanticPlan = if (deterministicPlan != null) {
                                        routeLabel = when {
                                            explicitUserApprovedFallback -> "deterministic_user_approved_fallback"
                                            redBallPlan != null -> "deterministic_red_ball"
                                            else -> "deterministic_scene_card"
                                        }
                                        diagnosticStage = "deterministic_scene_card"
                                        activePipelineStepLabel = "Building scene deterministically..."
                                        localScriptBrainStatus = if (explicitUserApprovedFallback) {
                                            "Running user-approved deterministic parser (not model-generated)..."
                                        } else if (redBallPlan != null) {
                                            "Building the deterministic red-ball animation (local model skipped)..."
                                        } else {
                                            "Building this supported scene locally (local model skipped)..."
                                        }
                                        SflipDiagnostics.log(
                                            "pipeline",
                                            "deterministic_route_selected",
                                            mapOf(
                                                "route" to routeLabel,
                                                "modelSkipped" to (localScriptModelFile != null),
                                                "userApprovedFallback" to explicitUserApprovedFallback,
                                                "totalFrames" to deterministicPlan.totalFrames,
                                                "subjects" to deterministicPlan.subjects.size,
                                            ),
                                        )
                                        deterministicPlan
                                    } else {
                                        val installed = File(context.filesDir, "models").listFiles { f -> f.name.startsWith("script-brain") && f.extension == "litertlm" }.orEmpty().toList()
                                        val avail = android.app.ActivityManager.MemoryInfo().also { (context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it) }.availMem
                                        val selectedModelFile = (if (LocalScriptBrain.isLoaded()) localScriptModelFile else LocalScriptBrain.chooseModel(installed, avail) ?: localScriptModelFile)
                                            ?: error("This script needs the local .litertlm model because it is outside the supported deterministic scene library.")
                                        diagnosticStage = "model_load"
                                        val wasWarm = LocalScriptBrain.isLoaded()
                                        activePipelineStepLabel = if (wasWarm) "Using warm local model..." else "Loading local model on CPU..."
                                        localScriptBrainStatus = if (wasWarm) {
                                            "Reusing warm local model in RAM..."
                                        } else {
                                            "Initializing the local model on the phone..."
                                        }
                                        LocalScriptBrain.loadModel(context, selectedModelFile, localModelDisplayName.takeIf { selectedModelFile == localScriptModelFile })
                                        isLocalModelLoaded = LocalScriptBrain.isLoaded()
                                        diagnosticStage = "compact_scene_card_inference"
                                        activePipelineStepLabel = "Running local model inference..."
                                        localScriptBrainStatus = "Understanding the script and planning its scenes..."
                                        SflipDiagnostics.log(
                                            "pipeline",
                                            "compact_scene_card_started",
                                            mapOf(
                                                "scriptChars" to sourceScript.length,
                                                "fps" to fps,
                                                "stageWidth" to selectedStage.widthPx,
                                                "stageHeight" to selectedStage.heightPx,
                                                "warmEngine" to wasWarm,
                                            ),
                                        )
                                        val assembledPlan = LocalScriptBrain.interpretSceneCardToPlan(
                                            script = sourceScript,
                                            fps = fps,
                                            stage = com.sarim.frameoverlay.model.AnimationStage(selectedStage.widthPx, selectedStage.heightPx),
                                            defaultDurationSec = defaultDurationSec,
                                        )
                                        diagnosticStage = "scene_card_assembly"
                                        SflipDiagnostics.log(
                                            "pipeline",
                                            "scene_card_assembled",
                                            mapOf("scenes" to assembledPlan.scenes.size, "subjects" to assembledPlan.subjects.size, "frames" to assembledPlan.totalFrames),
                                        )
                                        assembledPlan
                                    }
                                    planElapsedMs = android.os.SystemClock.elapsedRealtime() - planStartMs
                                    SflipDiagnostics.log("pipeline", "planner_succeeded", mapOf("route" to routeLabel, "planMs" to planElapsedMs, "totalFrames" to semanticPlan.totalFrames, "scenes" to semanticPlan.scenes.size, "subjects" to semanticPlan.subjects.size, "actions" to semanticPlan.actions.size))

                                    FrameLoader.setProductionPlan(semanticPlan)
                                    activeProductionPlan = semanticPlan
                                    diagnosticStage = "native_drawing_compile"
                                    activePipelineStepLabel = "Compiling ${semanticPlan.totalFrames} frames..."
                                    localScriptBrainStatus = "Compiling editable native frame artwork..."
                                    SflipDiagnostics.log("pipeline", "compiler_started", mapOf("totalFrames" to semanticPlan.totalFrames, "subjects" to semanticPlan.subjects.size))
                                    val compileStartMs = android.os.SystemClock.elapsedRealtime()
                                    val compiled = withContext(Dispatchers.Default) {
                                        NativeScriptDrawingCompiler.compile(
                                            plan = com.sarim.frameoverlay.parser.StyleProfiles.apply(semanticPlan, com.sarim.frameoverlay.generation.SflipStyle.load(context)),
                                            animateOnTwos = animateOnTwos,
                                            includeContactShadows = includeContactShadows,
                                        )
                                    }
                                    compileElapsedMs = android.os.SystemClock.elapsedRealtime() - compileStartMs
                                    require(compiled.frames.isNotEmpty()) {
                                        "The script did not produce any animation frames."
                                    }
                                    require(compiled.frames.size <= 10_000) {
                                        "The script creates ${compiled.frames.size} frames; split it into shorter scenes (10,000-frame import limit)."
                                    }
                                    require(compiled.frames.all { frame ->
                                        frame.backgroundStrokes.isNotEmpty() || frame.backgroundFills.isNotEmpty() ||
                                            frame.foregroundStrokes.isNotEmpty() || frame.foregroundFills.isNotEmpty()
                                    }) {
                                        "At least one frame has no drawing content. The animation was not imported."
                                    }
                                    // Auto-repair: fix colour drift and backdrop flicker before the quality gate; every repair is logged and shown.
                                    val (generated, repairNotes) = GeneratedAnimationVerifier.repair(semanticPlan, compiled)
                                    if (repairNotes.isNotEmpty()) {
                                        SflipDiagnostics.log("pipeline", "auto_repaired", mapOf("repairs" to repairNotes))
                                        localScriptBrainStatus = "Auto-repaired: ${repairNotes.joinToString("; ")}"
                                    }
                                    activePipelineStepLabel = "Verifying geometry & rendered pixels..."
                                    val verifyStartMs = android.os.SystemClock.elapsedRealtime()
                                    val verification = GeneratedAnimationVerifier.verify(
                                        plan = semanticPlan,
                                        project = generated,
                                        sourceScript = sourceScript,
                                    )
                                    verifyElapsedMs = android.os.SystemClock.elapsedRealtime() - verifyStartMs
                                    SflipDiagnostics.log(
                                        "pipeline",
                                        "verification_report",
                                        mapOf(
                                            "passed" to verification.passed,
                                            "checkCount" to verification.checks.size,
                                            "warnings" to verification.warnings,
                                            "failures" to verification.failures,
                                            "distinctFramesByLayer" to verification.metrics.distinctFrameCountsByLayer.mapKeys { "L${it.key}" },
                                            "displacements" to verification.metrics.subjectDisplacements,
                                        ),
                                    )
                                    if (!verification.passed) {
                                        diagnosticStage = "pre_import_quality_gate"
                                        val failureSummary = verification.failures.joinToString("; ")
                                        SflipDiagnostics.log(
                                            "pipeline",
                                            "verification_rejected",
                                            mapOf("failureCount" to verification.failures.size, "failures" to verification.failures),
                                        )
                                        throw IllegalStateException(
                                            "Animation quality check failed; studio import was stopped. $failureSummary"
                                        )
                                    }

                                    val rasterStartMs = android.os.SystemClock.elapsedRealtime()
                                    val rasterVerification = withContext(Dispatchers.Default) {
                                        GeneratedAnimationVerifier.verifyRenderedOutput(
                                            plan = semanticPlan,
                                            project = generated,
                                            vectorReport = verification,
                                        )
                                    }
                                    rasterVerifyElapsedMs = android.os.SystemClock.elapsedRealtime() - rasterStartMs
                                    SflipDiagnostics.log(
                                        "pipeline",
                                        "raster_verification_report",
                                        mapOf(
                                            "passed" to rasterVerification.passed,
                                            "sampledFrames" to rasterVerification.sampledFrameIndices,
                                            "visibleOpaquePixelsByLayer" to rasterVerification.visibleOpaquePixelsByLayer.mapKeys { "L${it.key}" },
                                            "mutatedAnimatedLayers" to rasterVerification.mutatedAnimatedLayers.map { "L$it" },
                                            "failures" to rasterVerification.failures,
                                            "rasterVerifyMs" to rasterVerifyElapsedMs,
                                        ),
                                    )
                                    if (rasterVerification.passed && verification.passed) {
                                        // System 1: only stories that passed both checks may promote lessons to VERIFIED.
                                        com.sarim.frameoverlay.parser.WordLessons.recordVerifiedStory(sourceScript)
                                        com.sarim.frameoverlay.parser.WordLessons.save(context)
                                    }
                                    if (!rasterVerification.passed) {
                                        diagnosticStage = "pre_import_raster_qa"
                                        val rasterSummary = rasterVerification.failures.joinToString("; ")
                                        throw IllegalStateException(
                                            "Rendered pixel verification failed; studio import was stopped. $rasterSummary"
                                        )
                                    }

                                    SflipDiagnostics.log("pipeline", "compiler_succeeded", mapOf("frames" to generated.frames.size, "strokes" to generated.frames.sumOf { it.backgroundStrokes.size + it.foregroundStrokes.size }, "fills" to generated.frames.sumOf { it.backgroundFills.size + it.foregroundFills.size }, "layers" to generated.layerNames.size, "qaPassed" to true, "rasterQaPassed" to true))
                                    FrameLoader.setProject(generated)
                                    activeProject = generated

                                    if (previewOnly) {
                                        diagnosticStage = "storyboard_preview"
                                        activePipelineStepLabel = "Rendering fast storyboard strip..."
                                        val previewFrames = withContext(Dispatchers.Default) {
                                            StoryboardPreviewGenerator.renderStrip(generated)
                                        }
                                        storyboardPreviewFrames = previewFrames
                                        previewedProject = generated
                                        previewRouteLabel = routeLabel
                                        val totalElapsedMs = android.os.SystemClock.elapsedRealtime() - pipelineStartMs
                                        lastPipelineTimingSummary =
                                            "Preview ($routeLabel, not yet imported): plan ${"%.2f".format(planElapsedMs / 1000.0)}s • " +
                                            "compile ${"%.2f".format(compileElapsedMs / 1000.0)}s • " +
                                            "verify ${verifyElapsedMs + rasterVerifyElapsedMs}ms • " +
                                            "total ${"%.2f".format(totalElapsedMs / 1000.0)}s"
                                        localScriptBrainStatus = "Storyboard preview ready (not yet imported to Native Studio). Tap Import & Open Studio to create the editable project."
                                        Toast.makeText(context, "Storyboard preview ready (${previewFrames.size} sampled frames).", Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }

                                    val framePainter = StoryBackdropPainter.framePainter(context, sourceScript, generated)
                                    diagnosticStage = "painting_background"
                                    activePipelineStepLabel = "Painting background..."
                                    val painted = keepScreenOnWhile(context) { StoryBackdropPainter.paint(context, sourceScript, generated) }
                                    val paintingNote = painted.status + if (framePainter != null) " Now painting every frame on the laptop." else if (com.sarim.frameoverlay.generation.LaptopPainter.load(context) != null) " Story too long for frame-by-frame painting (max 1000 frames)." else " Frame-by-frame painting needs the laptop painter."
                                    SflipDiagnostics.log("pipeline", "painting", mapOf("frameByFrame" to (framePainter != null), "backdrops" to painted.backdrops.size, "status" to paintingNote))
                                    Toast.makeText(context, paintingNote, Toast.LENGTH_LONG).show()
                                    diagnosticStage = "native_studio_import"
                                    activePipelineStepLabel = "Importing 0/${generated.frames.size} frames..."
                                    localScriptBrainStatus = "Importing frames into the native animation studio..."
                                    SflipDiagnostics.log("pipeline", "studio_import_started", mapOf("frames" to generated.frames.size, "stageWidth" to selectedStage.widthPx, "stageHeight" to selectedStage.heightPx))
                                    val importStartMs = android.os.SystemClock.elapsedRealtime()
                                    val importedProjectId = keepScreenOnWhile(context) { KinetiFrameProjectImporter.importProject(
                                        context = context,
                                        project = generated,
                                        audioImports = audioToImport,
                                        stage = targetStage,
                                        paintedBackdrops = painted.backdrops,
                                        paintFrame = framePainter,
                                        style = com.sarim.frameoverlay.generation.SflipStyle.load(context),
                                    ) { completed, total ->
                                        if (framePainter != null || completed % 5 == 0 || completed == total) {
                                            scope.launch {
                                                studioImportProgress = completed
                                                activePipelineStepLabel = if (framePainter != null) "Painting frames $completed/$total..." else "Importing $completed/$total frames..."
                                            }
                                        }
                                    } }
                                    importElapsedMs = android.os.SystemClock.elapsedRealtime() - importStartMs
                                    val totalElapsedMs = android.os.SystemClock.elapsedRealtime() - pipelineStartMs
                                    lastPipelineTimingSummary =
                                        "Last run ($routeLabel): plan ${"%.2f".format(planElapsedMs / 1000.0)}s • " +
                                        "compile ${"%.2f".format(compileElapsedMs / 1000.0)}s • " +
                                        "verify ${verifyElapsedMs + rasterVerifyElapsedMs}ms • " +
                                        "import ${"%.2f".format(importElapsedMs / 1000.0)}s • " +
                                        "total ${"%.2f".format(totalElapsedMs / 1000.0)}s"
                                    SflipDiagnostics.log(
                                        "pipeline",
                                        "timing_summary",
                                        mapOf(
                                            "selectedRoute" to selectedRoute,
                                            "route" to routeLabel,
                                            "planMs" to planElapsedMs,
                                            "compileMs" to compileElapsedMs,
                                            "verifyMs" to verifyElapsedMs,
                                            "rasterVerifyMs" to rasterVerifyElapsedMs,
                                            "importMs" to importElapsedMs,
                                            "totalMs" to totalElapsedMs,
                                            "warningCount" to verification.warnings.size,
                                            "modelWarm" to LocalScriptBrain.isLoaded(),
                                        ),
                                    )
                                    SflipDiagnostics.log("pipeline", "studio_import_succeeded", mapOf("projectId" to importedProjectId.toString(), "frames" to generated.frames.size, "importMs" to importElapsedMs))
                                    pendingAudioImports = emptyList()
                                    val strokeCount = activeProject.frames.sumOf {
                                        it.backgroundStrokes.size + it.foregroundStrokes.size
                                    }
                                    val fillCount = activeProject.frames.sumOf {
                                        it.backgroundFills.size + it.foregroundFills.size
                                    }
                                    localScriptBrainStatus = if (routeLabel.startsWith("deterministic")) {
                                        "Deterministic animation verified and imported to native studio."
                                    } else {
                                        "Model-planned animation verified and imported to native studio."
                                    }
                                    Toast.makeText(
                                        context,
                                        "Drew ${activeProject.frames.size} frames locally ($strokeCount strokes, $fillCount fills) and opened the editable native project.",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                    context.startActivity(NativeEditorActivity.createIntent(context, importedProjectId))
                                } catch (cancelled: CancellationException) {
                                    SflipDiagnostics.log("pipeline", "cancelled", mapOf("stage" to diagnosticStage))
                                    localScriptBrainStatus = "Script generation cancelled. You can safely try again."
                                    Toast.makeText(context, localScriptBrainStatus, Toast.LENGTH_LONG).show()
                                } catch (error: Throwable) {
                                    val failureCategory = (error as? LocalModelStageException)?.category?.name ?: "UNCLASSIFIED"
                                    SflipDiagnostics.log(
                                        "pipeline",
                                        "failed",
                                        mapOf(
                                            "stage" to diagnosticStage,
                                            "selectedRoute" to selectedRoute,
                                            "failureCategory" to failureCategory,
                                            "fallbackSubstituted" to false,
                                        ),
                                        error,
                                    )
                                    val errorMessage = error.message ?: "Local script drawing failed."
                                    localScriptBrainStatus = errorMessage
                                    val canOfferDeterministicFallback = selectedRoute == "local_model" &&
                                        (RedBallBouncePlanFactory.supports(sourceScript) ||
                                            DeterministicSceneCardFallback.supports(sourceScript, fps, defaultDurationSec))
                                    if (canOfferDeterministicFallback) {
                                        pendingFallbackScript = sourceScript
                                        pendingFallbackFailureStage = diagnosticStage
                                        pendingFallbackFailureReason = errorMessage
                                    }
                                    Toast.makeText(context, localScriptBrainStatus, Toast.LENGTH_LONG).show()
                                } finally {
                                    SflipDiagnostics.log("pipeline", "finished", mapOf("lastStage" to diagnosticStage, "modelWarm" to LocalScriptBrain.isLoaded()))
                                    isLocalModelLoaded = LocalScriptBrain.isLoaded()
                                    activePipelineStepLabel = null
                                    isGeneratingLocalDrawing = false
                                    isImportingToStudio = false
                                    localTaskJob = null
                                }
                            }
                        }

                        if (pendingFallbackScript != null) {
                            AlertDialog(
                                onDismissRequest = {
                                    pendingFallbackScript = null
                                    pendingFallbackFailureStage = null
                                    pendingFallbackFailureReason = null
                                },
                                title = { Text("Selected local model did not finish") },
                                text = {
                                    Text(
                                        "Stage: ${pendingFallbackFailureStage.orEmpty()}\n\n" +
                                            "${pendingFallbackFailureReason.orEmpty()}\n\n" +
                                            "No fallback was substituted automatically. This script is supported by Sflip's deterministic local parser. " +
                                            "Would you like to run the deterministic parser instead for this request?"
                                    )
                                },
                                confirmButton = {
                                    TextButton(
                                        onClick = {
                                            val approvedScript = pendingFallbackScript
                                            pendingFallbackScript = null
                                            pendingFallbackFailureStage = null
                                            pendingFallbackFailureReason = null
                                            if (approvedScript != null) {
                                                SflipDiagnostics.log("pipeline", "fallback_approved_by_user", mapOf("scriptChars" to approvedScript.length))
                                                runLocalAnimationPipeline(approvedScript, explicitUserApprovedFallback = true)
                                            }
                                        },
                                    ) { Text("Use Deterministic Parser") }
                                },
                                dismissButton = {
                                    TextButton(
                                        onClick = {
                                            SflipDiagnostics.log("pipeline", "fallback_declined_by_user")
                                            pendingFallbackScript = null
                                            pendingFallbackFailureStage = null
                                            pendingFallbackFailureReason = null
                                        },
                                    ) { Text("Keep Model Route") }
                                },
                            )
                        }

                        Button(
                            enabled = !isGeneratingLocalDrawing && !isImportingToStudio && !isLoadingLocalModel && scriptText.isNotBlank() && (localScriptModelFile != null || RedBallBouncePlanFactory.supports(scriptText) || DeterministicSceneCardFallback.supports(scriptText, fps, defaultDurationSec)),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { runLocalAnimationPipeline(scriptText, explicitUserApprovedFallback = false) },
                        ) {
                            if (isGeneratingLocalDrawing || isImportingToStudio) {
                                CircularProgressIndicator(modifier = Modifier.height(18.dp))
                                Text(" ${activePipelineStepLabel ?: "Working..."}")
                            } else {
                                Text("Draw Script Locally & Open Native Studio")
                            }
                        }
                        OutlinedButton(
                            enabled = !isGeneratingLocalDrawing && !isImportingToStudio && !isLoadingLocalModel && !isRunningBenchmark && scriptText.isNotBlank() && (localScriptModelFile != null || RedBallBouncePlanFactory.supports(scriptText) || DeterministicSceneCardFallback.supports(scriptText, fps, defaultDurationSec)),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { runLocalAnimationPipeline(scriptText, explicitUserApprovedFallback = false, previewOnly = true) },
                        ) { Text("Preview Storyboard First (Fast)") }
                        if (storyboardPreviewFrames.isNotEmpty() && previewedProject != null) {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "Storyboard preview (not yet imported to Native Studio)",
                                        style = MaterialTheme.typography.titleSmall,
                                    )
                                    Text(
                                        "Sampled ${storyboardPreviewFrames.size} frames from ${previewedProject?.frames?.size ?: 0} total frames" + (previewRouteLabel?.let { " • Route: $it" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        storyboardPreviewFrames.forEach { sample ->
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Image(
                                                    bitmap = sample.bitmap.asImageBitmap(),
                                                    contentDescription = sample.label,
                                                    modifier = Modifier
                                                        .width(120.dp)
                                                        .aspectRatio(16f / 9f)
                                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
                                                )
                                                Text(sample.label, style = MaterialTheme.typography.labelSmall)
                                            }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            enabled = !isImportingToStudio && !isGeneratingLocalDrawing,
                                            onClick = {
                                                val projToImport = previewedProject ?: return@Button
                                                isImportingToStudio = true
                                                studioImportProgress = 0
                                                activePipelineStepLabel = "Importing 0/${projToImport.frames.size} frames..."
                                                val audioToImport = pendingAudioImports
                                                val targetStage = StageDimensions(selectedStage.widthPx, selectedStage.heightPx)
                                                localTaskJob = scope.launch {
                                                    try {
                                                        val framePainter = StoryBackdropPainter.framePainter(context, scriptText, projToImport)
                                                        activePipelineStepLabel = "Painting background..."
                                                        val painted = keepScreenOnWhile(context) { StoryBackdropPainter.paint(context, scriptText, projToImport) }
                                                        Toast.makeText(context, painted.status, Toast.LENGTH_LONG).show()
                                                        val importedId = keepScreenOnWhile(context) { KinetiFrameProjectImporter.importProject(
                                                            context = context,
                                                            project = projToImport,
                                                            audioImports = audioToImport,
                                                            stage = targetStage,
                                                            paintedBackdrops = painted.backdrops,
                                                            paintFrame = framePainter,
                                                            style = com.sarim.frameoverlay.generation.SflipStyle.load(context),
                                                        ) { completed, total ->
                                                            if (completed % 5 == 0 || completed == total) {
                                                                scope.launch {
                                                                    studioImportProgress = completed
                                                                    activePipelineStepLabel = "Importing $completed/$total frames..."
                                                                }
                                                            }
                                                        } }
                                                        pendingAudioImports = emptyList()
                                                        storyboardPreviewFrames = emptyList()
                                                        previewedProject = null
                                                        localScriptBrainStatus = "Previewed animation imported to Native Studio."
                                                        context.startActivity(NativeEditorActivity.createIntent(context, importedId))
                                                    } catch (cancelled: CancellationException) {
                                                        localScriptBrainStatus = "Import cancelled."
                                                    } catch (err: Throwable) {
                                                        localScriptBrainStatus = err.message ?: "Import failed."
                                                        Toast.makeText(context, localScriptBrainStatus, Toast.LENGTH_LONG).show()
                                                    } finally {
                                                        activePipelineStepLabel = null
                                                        isImportingToStudio = false
                                                        localTaskJob = null
                                                    }
                                                }
                                            },
                                        ) { Text("Import & Open Studio") }
                                        OutlinedButton(
                                            enabled = !isImportingToStudio,
                                            onClick = {
                                                storyboardPreviewFrames = emptyList()
                                                previewedProject = null
                                                previewRouteLabel = null
                                            },
                                        ) { Text("Clear") }
                                    }
                                }
                            }
                        }
                        if (isGeneratingLocalDrawing || isImportingToStudio) {
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { localTaskJob?.cancel() },
                            ) { Text("Cancel Current Step") }
                        }
                        lastPipelineTimingSummary?.let { summary ->
                            Text(
                                summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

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
                        ) { if (isGeneratingPlan) CircularProgressIndicator(modifier = Modifier.height(18.dp)) else Text("Generate Text-Assisted Production Plan (Optional)") }

                        Card(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Native script drawing", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "The primary route first interprets the complete script with a text-only model running locally on your phone. It builds a structured scene/subject/action/timing plan, then Sflip uses its own native drawing code to create editable frame artwork. No image-generation service creates the drawings.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "The semantic planner is no longer limited to scanning the original script for a fixed list of words. The current procedural renderer still has limited character/prop construction and is not yet a general-purpose artist; inspect the output and expect further improvements to multi-character, species and pose drawing.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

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
                                                            NativeEditorActivity.createIntent(context, runResult.importResult.projectId)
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
                                                        NativeEditorActivity.createIntent(context, imported.projectId)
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
                                        savedChars = AssetBank.getAllCharacters(); savedStamps = AssetBank.getAllStamps()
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
                        ) { if (isGeneratingAi) CircularProgressIndicator(modifier = Modifier.height(18.dp)) else Text("Generate Text-Assisted Vector Draft (Optional)") }

                        Text(
                            "Text-assisted vector plans are optional and are not image generation. Review the resulting strokes and frame consistency before treating them as finished animation. For the primary local route, use “Draw Script Locally & Open Native Studio” above.",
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
                                    result.onSuccess { importedProjectId ->
                                        pendingAudioImports = emptyList()
                                        val audioSuffix = if (audioToImport.isNotEmpty()) " with ${audioToImport.size} music/SFX clips" else ""
                                        Toast.makeText(
                                            context,
                                            "Imported ${projectToImport.frames.size} frames$audioSuffix into Full Studio.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                        context.startActivity(
                                            NativeEditorActivity.createIntent(context, importedProjectId)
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

                        Text("Optional text-only planning backend (never used to generate artwork)", style = MaterialTheme.typography.titleSmall)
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
                            value = apiKeyOrUrl,
                            onValueChange = { apiKeyOrUrl = it },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (selectedProvider == AiModelProvider.LOCAL_OLLAMA) "Ollama URL" else "${selectedProvider.displayName} API Key") },
                            visualTransformation = if (selectedProvider == AiModelProvider.LOCAL_OLLAMA || showApiKey) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = if (selectedProvider != AiModelProvider.LOCAL_OLLAMA) {
                                {
                                    IconButton(onClick = { showApiKey = !showApiKey }) {
                                        Icon(
                                            if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (showApiKey) "Hide API key" else "Show API key",
                                        )
                                    }
                                }
                            } else null,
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

                    2 -> {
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

                }
            }

        }
    }
}

/** Painting can take many minutes; a sleeping screen can drop Wi-Fi to the laptop and stop the work. */
private suspend fun <T> keepScreenOnWhile(context: android.content.Context, block: suspend () -> T): T {
    val window = (context as? android.app.Activity)?.window
    window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    try {
        return block()
    } finally {
        window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}

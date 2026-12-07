package com.sarim.frameoverlay

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.appViewModelFactory
import com.donnclab.kinetiframe.designsystem.theme.KinetiFrameTheme
import com.donnclab.kinetiframe.preferences.model.AppTheme
import com.donnclab.kinetiframe.presentation.common.LocalAppPreferences
import com.donnclab.kinetiframe.presentation.common.LocalRememberPenColour
import com.donnclab.kinetiframe.presentation.common.LocalShowMenuLabels
import com.donnclab.kinetiframe.presentation.project.ProjectDraftSession
import com.donnclab.kinetiframe.presentation.project.ProjectDraftSessionIntent
import com.donnclab.kinetiframe.presentation.settings.SettingsIntent
import com.donnclab.kinetiframe.presentation.settings.SettingsViewModel
import com.donnclab.kinetiframe.presentation.studio.EditorScreen
import com.donnclab.kinetiframe.presentation.studio.StudioViewModel
import com.donnclab.kinetiframe.presentation.studio.editor.EditorStorageViewModel
import com.donnclab.kinetiframe.presentation.studio.color.ScreenColorPickerHost
import com.donnclab.kinetiframe.studio.AnimationState
import com.donnclab.kinetiframe.studio.LayerState
import com.donnclab.kinetiframe.studio.SceneState
import com.donnclab.kinetiframe.studio.StudioIntent
import com.donnclab.kinetiframe.studio.StudioMode
import com.donnclab.kinetiframe.studio.layersForFrame
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.core.document.Layer
import com.donnclab.kinetiframe.core.document.LayerType
import com.donnclab.kinetiframe.core.document.ProjectSaveDocument
import com.donnclab.kinetiframe.core.document.TouchPoint
import com.donnclab.kinetiframe.ui.LocalViewModelFactory
import com.donnclab.kinetiframe.ui.appViewModel
import com.sarim.frameoverlay.pipeline.NativeStudioStrokeBatch
import com.sarim.frameoverlay.pipeline.NativeStudioStrokeCommand
import com.sarim.frameoverlay.pipeline.NativeStudioStrokeDispatcher
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import kotlin.math.min

/**
 * Opens the exact imported project in the native editor and exposes its same keyed
 * StudioViewModel to Sflip's automation bridge. No second renderer or detached frame cache.
 */
class NativeEditorActivity : ComponentActivity() {
    override fun finish() {
        SflipDiagnostics.log("editor", "finished")
        super.finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val projectId = intent.getStringExtra(EXTRA_PROJECT_ID)
        if (projectId.isNullOrBlank()) {
            SflipDiagnostics.log("editor", "missing_project_id")
            finish()
            return
        }
        SflipDiagnostics.log("editor", "opened", mapOf("projectId" to projectId))
        val factory = appViewModelFactory((application as KinetiFrameApplication).container)
        setContent {
            val settings: SettingsViewModel = androidx.lifecycle.viewmodel.compose.viewModel(factory = factory)
            val settingsState by settings.state.collectAsStateWithLifecycle()
            val preferences = settingsState.preferences
            val rememberPenColour: (Int) -> Unit = remember(settings) {
                { argb -> settings.handleIntent(SettingsIntent.PenColour(argb)) }
            }
            val dark = when (preferences.theme) {
                AppTheme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                AppTheme.LIGHT -> false
                AppTheme.DARK -> true
            }
            androidx.compose.runtime.CompositionLocalProvider(
                LocalAppPreferences provides preferences,
                LocalRememberPenColour provides rememberPenColour,
                LocalViewModelFactory provides factory,
                LocalShowMenuLabels provides preferences.showMenuLabels,
            ) {
                KinetiFrameTheme(darkTheme = dark, dynamicColor = false) {
                    ScreenColorPickerHost {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.background,
                        ) {
                            NativeEditorHost(
                                projectId = projectId,
                                onExit = {
                                    SflipDiagnostics.log("editor", "exit_requested", mapOf("projectId" to projectId))
                                    finish()
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_PROJECT_ID = "com.sarim.frameoverlay.extra.NATIVE_PROJECT_ID"

        fun createIntent(context: Context, projectId: String): Intent =
            Intent(context, NativeEditorActivity::class.java)
                .putExtra(EXTRA_PROJECT_ID, projectId)
    }
}

/**
 * Generated projects place a non-editable paper/background lane at index zero.
 * Start the editor on visible, unlocked raster artwork instead of silently selecting
 * the paper lane; retain a valid existing raster selection when one was saved.
 */
internal fun resolveInitialEditableLayerIndex(layers: List<Layer>, preferredIndex: Int): Int {
    val preferred = layers.getOrNull(preferredIndex)
    if (preferred != null &&
        preferred.type == LayerType.RASTER &&
        preferred.isVisible &&
        !preferred.isLocked
    ) {
        return preferredIndex
    }
    val firstEditableRaster = layers.indexOfFirst {
        it.type == LayerType.RASTER && it.isVisible && !it.isLocked
    }
    if (firstEditableRaster >= 0) return firstEditableRaster
    val firstEditable = layers.indexOfFirst { it.isVisible && !it.isLocked }
    return firstEditable.takeIf { it >= 0 } ?: 0
}

@Composable
private fun NativeEditorHost(projectId: String, onExit: () -> Unit) {
    val context = LocalContext.current
    val storage: EditorStorageViewModel = appViewModel()
    val draft: ProjectDraftSession = viewModel(key = "project-draft-$projectId")
    val draftState by draft.state.collectAsState()
    val editorCacheDir = remember(projectId, draftState.id) {
        File(context.cacheDir, "editor-scratch/${draftState.id}/frames")
    }
    val editorFilesDir = remember(projectId) { storage.projectDirectory(projectId) }

    var loadedDocument by remember(projectId) { mutableStateOf<ProjectSaveDocument?>(null) }
    var openedFromSave by remember(projectId) { mutableStateOf(false) }
    var loadError by remember(projectId) { mutableStateOf<String?>(null) }

    LaunchedEffect(projectId, draftState.ready) {
        if (loadedDocument != null || loadError != null) return@LaunchedEffect
        val isFreshOpen = !draftState.ready
        val draftFrames = editorCacheDir.takeIf { isFreshOpen }
        when (val result = storage.openProject(projectId, draftFrames)) {
            is StoreResult.Value -> {
                openedFromSave = isFreshOpen
                draft.handleIntent(ProjectDraftSessionIntent.Prepared)
                loadedDocument = result.value
            }
            is StoreResult.Failure -> loadError = result.message
        }
    }

    val document = loadedDocument
    when {
        loadError != null -> {
            BackHandler(onBack = onExit)
            Column(
                modifier = Modifier.fillMaxSize().statusBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text("Could not open this animation project.", style = MaterialTheme.typography.titleMedium)
                Text(loadError.orEmpty(), modifier = Modifier.padding(top = 8.dp))
                OutlinedButton(onClick = onExit, modifier = Modifier.padding(top = 16.dp)) { Text("Back to Sflip") }
            }
        }
        document == null -> {
            BackHandler(onBack = onExit)
            Box(Modifier.fillMaxSize().statusBarsPadding(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
                Text("Opening native animation project…", modifier = Modifier.padding(top = 64.dp))
            }
        }
        else -> {
            val initialState = remember(document) {
                val firstFrameLayers = document.frameLayers[0] ?: document.project.layers
                com.donnclab.kinetiframe.studio.StudioState(
                    project = document.project,
                    scene = SceneState(nodes = document.project.nodes),
                    animation = AnimationState(
                        totalFrames = document.totalFrames,
                        fps = document.project.fps,
                    ),
                    layers = LayerState(
                        layers = firstFrameLayers,
                        frameLayers = document.frameLayers,
                        linkedCels = document.linkedCels,
                        activeLayerIndex = resolveInitialEditableLayerIndex(firstFrameLayers, document.activeLayerIndex),
                    ),
                )
            }

            // This is the exact key and creation payload EditorScreen uses. Creating it here first
            // gives the automation panel the same instance; EditorScreen's later lookup is a cache hit.
            val editor: StudioViewModel = appViewModel(key = "editor-$projectId") {
                set(
                    StudioViewModel.ArgumentsKey,
                    StudioViewModel.Arguments(
                        cacheDir = editorCacheDir,
                        filesDir = editorFilesDir,
                        initialEditorState = initialState,
                        runtimeRigAssetManager = null,
                        openedFromSave = openedFromSave,
                    ),
                )
            }

            Column(Modifier.fillMaxSize()) {
                Surface(
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = onExit) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Sflip",
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Back to Sflip")
                        }
                        Text(
                            text = "${document.totalFrames} frames • ${document.project.fps} FPS",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    EditorScreen(
                        projectId = projectId,
                        initialEditorState = initialState,
                        onHomeClick = onExit,
                        onBackClick = onExit,
                    )
                    NativeStudioAutomationPanel(
                        editor = editor,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
            }
            // Registered AFTER EditorScreen so system predictive-back / back button reliably
            // returns to MainActivity in Compose's LIFO BackHandler dispatcher stack.
            BackHandler(enabled = true, onBack = onExit)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NativeStudioAutomationPanel(editor: StudioViewModel, modifier: Modifier = Modifier) {
    val state by editor.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showConfirmation by remember { mutableStateOf(false) }
    var showSheet by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Connected to the visible native editor session.") }

    FloatingActionButton(
        onClick = { showSheet = true },
        modifier = modifier.padding(16.dp),
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Icon(Icons.Default.AutoAwesome, contentDescription = "Open Sflip automation tools")
    }

    if (showSheet) {
        ModalBottomSheet(onDismissRequest = { showSheet = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Sflip automation", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Connected to the visible native editor • Frame ${state.animation.currentFrame + 1}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(message, style = MaterialTheme.typography.bodyMedium)
                Button(
                    onClick = { showConfirmation = true },
                    enabled = !running && state.scene.studioMode == StudioMode.RASTER_DRAWING && !state.animation.isPlaying,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (running) CircularProgressIndicator() else Text("Test editable native stroke")
                }
                Text(
                    "The test creates a separate raster layer and uses the editor's native undo history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!running) showConfirmation = false },
            title = { Text("Add a test stroke?") },
            text = {
                Text(
                    "Sflip will create a separate raster layer named “Sflip Automation Test” " +
                        "and draw a short sample stroke on the current frame. Your existing artwork is not painted over.",
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !running,
                    onClick = {
                        showConfirmation = false
                        scope.launch {
                            running = true
                            message = "Preparing a separate raster test layer…"
                            try {
                                val before = editor.state.value
                                check(before.scene.studioMode == StudioMode.RASTER_DRAWING) {
                                    "Switch the editor to Raster Drawing mode first."
                                }
                                check(!before.animation.isPlaying) { "Pause playback before testing automation." }
                                val frame = before.animation.currentFrame
                                val previousLayerIds = before.layersForFrame(frame).map { it.id }.toSet()

                                editor.handleIntent(StudioIntent.Layer.AddLayer(LayerType.RASTER))
                                editor.hasUnsavedChanges()
                                var current = editor.state.value
                                var layers = current.layersForFrame(frame)
                                var newLayer = layers.firstOrNull { it.id !in previousLayerIds }
                                    ?: error("The native editor did not create a new raster layer.")
                                var layerIndex = layers.indexOfFirst { it.id == newLayer.id }
                                editor.handleIntent(StudioIntent.Layer.SelectLayer(layerIndex))
                                editor.handleIntent(StudioIntent.Layer.RenameLayer(layerIndex, "Sflip Automation Test"))
                                editor.hasUnsavedChanges()

                                current = editor.state.value
                                layers = current.layersForFrame(frame)
                                newLayer = layers.firstOrNull { it.id !in previousLayerIds }
                                    ?: error("The test layer disappeared before drawing.")
                                layerIndex = layers.indexOfFirst { it.id == newLayer.id }
                                check(newLayer.type == LayerType.RASTER && newLayer.isVisible && !newLayer.isLocked) {
                                    "The new test layer is not editable."
                                }

                                val width = current.project.stage.width
                                val height = current.project.stage.height
                                val brushSize = (min(width, height) * 0.012f).coerceIn(2f, 64f)
                                val points = listOf(
                                    TouchPoint(width * 0.04f, height * 0.04f),
                                    TouchPoint(width * 0.075f, height * 0.075f),
                                    TouchPoint(width * 0.11f, height * 0.04f),
                                )
                                message = "Submitting through native drawing history…"
                                val receipt = NativeStudioStrokeDispatcher(editor).execute(
                                    NativeStudioStrokeBatch(
                                        batchId = "sflip-test-${UUID.randomUUID()}",
                                        commands = listOf(
                                            NativeStudioStrokeCommand(
                                                commandId = "sflip-test-stroke-${UUID.randomUUID()}",
                                                frameIndex = frame,
                                                layerId = newLayer.id,
                                                points = points,
                                                color = android.graphics.Color.MAGENTA,
                                                sizePx = brushSize,
                                            ),
                                        ),
                                    ),
                                ).receipts.single()

                                message = when {
                                    receipt.pixelsChanged ->
                                        "Native stroke completed; raster pixels changed. Undo/redo is owned by the editor."
                                    receipt.operationSettled ->
                                        "Native stroke completed, but no pixel change was measured. Check the layer and canvas."
                                    else -> "Stroke was not confirmed."
                                }
                            } catch (error: Throwable) {
                                message = error.message ?: "Native stroke test failed."
                            } finally {
                                running = false
                            }
                        }
                    },
                ) { Text("Create test layer and draw") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmation = false }, enabled = !running) { Text("Cancel") }
            },
        )
    }
}

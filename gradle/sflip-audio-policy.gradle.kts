// Apply Sflip's audio-only policy to the pinned KinetiFrame source before compilation.
// The submodule remains pinned; imported music and SFX editing are deliberately preserved.
val sflipAudioOnlyPatch = tasks.register("applySflipAudioOnlyKinetiFramePatch") {
    group = "build setup"
    notCompatibleWithConfigurationCache("Patches the pinned KinetiFrame checkout before compilation.")
    doLast {
        val base = "modules/presentation/src/main/java/com/donnclab/kinetiframe/presentation/"
        fun replace(path: String, before: String, after: String) {
            val file = rootProject.file("KinetiFrame/" + path)
            check(file.isFile) { "Missing pinned KinetiFrame source: " + path }
            val text = file.readText()
            val count = Regex(Regex.escape(before)).findAll(text).count()
            when {
                count == 1 -> file.writeText(text.replace(before, after))
                count == 0 && after.isNotEmpty() && after in text -> Unit
                count == 0 && after.isEmpty() -> Unit
                else -> error("Unsafe Sflip audio-policy patch anchor in " + path + " (matches=" + count + ")")
            }
        }
        fun delete(path: String) {
            val file = rootProject.file("KinetiFrame/" + path)
            if (file.exists()) check(file.delete()) { "Could not disable voice-over source: " + path }
        }
        replace(base + "studio/editor/EditorWorkspace.kt", """    VoiceOverFlow(viewModel, media, ui, scope)
""", "")
        replace(base + "studio/editor/EditorPanels.kt", """    var showRecordAudioDialog by mutableStateOf(false)
""", "")
        replace(base + "studio/timeline/TimelineAssetSourceMenu.kt", """import androidx.compose.material.icons.filled.Mic
""", "")
        replace(base + "studio/timeline/TimelineAssetSourceMenu.kt", """    val onRecordAudio: () -> Unit,
""", "")
        replace(base + "studio/timeline/TimelineAssetSourceMenu.kt", "/** Choose a media kind first; importing and recording are sources of Audio, not kinds. */", "/** Choose a media kind first; importing audio is a source, not a separate kind. */")
        replace(base + "studio/timeline/TimelineAssetSourceMenu.kt", "    val (onActor, onImportAudio, onRecordAudio, onVideo, onLibrary) = actions", "    val (onActor, onImportAudio, onVideo, onLibrary) = actions")
        replace(base + "studio/timeline/TimelineAssetSourceMenu.kt", """            ContextIconAction(Icons.Default.Mic, stringResource(R.string.asset_source_record_audio), onRecordAudio),
""", "")
        replace(base + "studio/timeline/TimelineAssetSourceMenu.kt", "    TimelineAssetSourceMenu(true, {}, AssetSourceActions({}, {}, {}, {}, {}))", "    TimelineAssetSourceMenu(true, {}, AssetSourceActions({}, {}, {}, {}))")
        replace(base + "studio/timeline/ActorPerformancePicker.kt", """ * Root menu: Add Actor Performance / Import Audio / Record Audio / Import Video. Choosing
""", """ * Root menu: Add Actor Performance / Import Audio / Import Video. Choosing
""")
        replace(base + "studio/timeline/ActorPerformancePicker.kt", """    onRecordAudio: () -> Unit = {},
""", "")
        replace(base + "studio/timeline/ActorPerformancePicker.kt", """                onRecordAudio = {
                    onRecordAudio()
                    closeMenu()
                },
""", "")
        replace(base + "studio/editor/EditorBottomBarSlot.kt", """                onRecordAudio = closeThen { commands.pickers.recordAudio() },
""", "")
        val pickers = base + "studio/editor/EditorMediaPickers.kt"
        listOf("import android.Manifest\n", "import android.content.Context\n", "import android.content.pm.PackageManager\n", "import androidx.compose.ui.platform.LocalContext\n", "import androidx.core.content.ContextCompat\n").forEach { replace(pickers, it, "") }
        replace(pickers, """    private val context: Context,
""", "")
        replace(pickers, """    private val recordPermission: ManagedActivityResultLauncher<String, Boolean>,
    private val onRecord: () -> Unit,
""", "")
        replace(pickers, """    fun recordAudio() {
        val permission = Manifest.permission.RECORD_AUDIO
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        if (granted) onRecord() else recordPermission.launch(permission)
    }
""", "")
        replace(pickers, """    val recordPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            ui.panels.showRecordAudioDialog = true
        } else {
            messages.audioError = UiText.Resource(R.string.editor_mic_permission)
        }
    }
    return EditorMediaPickers(LocalContext.current, background, frameImage, audio, video, recordPermission) {
        ui.panels.showRecordAudioDialog = true
    }""", """    return EditorMediaPickers(background, frameImage, audio, video)""")
        val test = "modules/presentation/src/androidTest/java/com/donnclab/kinetiframe/presentation/studio/timeline/CanvasFirstStudioTest.kt"
        replace(test, "AssetSourceActions({}, { imported = true }, {}, {}, {})", "AssetSourceActions({}, { imported = true }, {}, {})")
        replace(test, """        compose.onNodeWithContentDescription("Record audio").assertExists()
""", """        compose.onNodeWithContentDescription("Record audio").assertDoesNotExist()
""")
        replace("app/src/main/AndroidManifest.xml", """    <!-- In-app voice-over/audio recording for the timeline audio tracks (see AudioManager). -->
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
""", "")
        delete(base + "studio/editor/VoiceOverFlow.kt")
        delete(base + "studio/editor/VoiceOverRecorderDialog.kt")
        delete(base + "studio/editor/VoiceOverTrimDialog.kt")
        check("importAudio()" in rootProject.file("KinetiFrame/" + pickers).readText()) { "Audio import was removed" }
        check("audio/*" in rootProject.file("KinetiFrame/" + pickers).readText()) { "Audio picker was removed" }
        check("RECORD_AUDIO" !in rootProject.file("KinetiFrame/app/src/main/AndroidManifest.xml").readText()) { "KinetiFrame still requests microphone permission" }
        check("RECORD_AUDIO" !in rootProject.file("app/src/main/AndroidManifest.xml").readText()) { "Sflip still requests microphone permission" }
        check("Record audio" !in rootProject.file("KinetiFrame/" + base + "studio/timeline/TimelineAssetSourceMenu.kt").readText()) { "Voice-over menu entry remains" }
    }
}
gradle.projectsEvaluated {
    listOf(":presentation", ":kinetiframe-app").forEach { path ->
        project(path).tasks.configureEach {
            if (name.startsWith("compile") || name.startsWith("ksp")) dependsOn(sflipAudioOnlyPatch)
        }
    }
}

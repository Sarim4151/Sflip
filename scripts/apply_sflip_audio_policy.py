#!/usr/bin/env python3
"""Apply Sflip's audio-only policy to the pinned KinetiFrame checkout.

This intentionally removes voice-over recording UI while preserving imported audio,
background music, and sound-effect workflows. The script is idempotent and validates
critical postconditions before Gradle compilation proceeds.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
KINETIFRAME = ROOT / "KinetiFrame"
BASE = Path("modules/presentation/src/main/java/com/donnclab/kinetiframe/presentation")


def replace(relative_path: str, before: str, after: str) -> None:
    path = KINETIFRAME / relative_path
    if not path.is_file():
        raise RuntimeError(f"Missing pinned KinetiFrame source: {relative_path}")
    content = path.read_text(encoding="utf-8")
    count = content.count(before)
    if count == 1:
        path.write_text(content.replace(before, after), encoding="utf-8")
    elif count == 0 and ((after and after in content) or not after):
        return
    else:
        raise RuntimeError(
            f"Unsafe Sflip audio-policy patch anchor in {relative_path} (matches={count})"
        )


def delete(relative_path: str) -> None:
    path = KINETIFRAME / relative_path
    if path.exists():
        if not path.is_file():
            raise RuntimeError(f"Expected a source file, found another path: {relative_path}")
        path.unlink()


def main() -> None:
    if not KINETIFRAME.is_dir():
        raise RuntimeError("KinetiFrame submodule is not checked out.")

    base = BASE.as_posix() + "/"
    replace(
        base + "studio/editor/EditorWorkspace.kt",
        "    VoiceOverFlow(viewModel, media, ui, scope)\n",
        "",
    )
    replace(
        base + "studio/editor/EditorPanels.kt",
        "    var showRecordAudioDialog by mutableStateOf(false)\n",
        "",
    )
    replace(
        base + "studio/timeline/TimelineAssetSourceMenu.kt",
        "import androidx.compose.material.icons.filled.Mic\n",
        "",
    )
    replace(
        base + "studio/timeline/TimelineAssetSourceMenu.kt",
        "    val onRecordAudio: () -> Unit,\n",
        "",
    )
    replace(
        base + "studio/timeline/TimelineAssetSourceMenu.kt",
        "/** Choose a media kind first; importing and recording are sources of Audio, not kinds. */",
        "/** Choose a media kind first; importing audio is a source, not a separate kind. */",
    )
    replace(
        base + "studio/timeline/TimelineAssetSourceMenu.kt",
        "    val (onActor, onImportAudio, onRecordAudio, onVideo, onLibrary) = actions",
        "    val (onActor, onImportAudio, onVideo, onLibrary) = actions",
    )
    replace(
        base + "studio/timeline/TimelineAssetSourceMenu.kt",
        "            ContextIconAction(Icons.Default.Mic, stringResource(R.string.asset_source_record_audio), onRecordAudio),\n",
        "",
    )
    replace(
        base + "studio/timeline/TimelineAssetSourceMenu.kt",
        "    TimelineAssetSourceMenu(true, {}, AssetSourceActions({}, {}, {}, {}, {}))",
        "    TimelineAssetSourceMenu(true, {}, AssetSourceActions({}, {}, {}, {}))",
    )
    replace(
        base + "studio/timeline/ActorPerformancePicker.kt",
        " * Root menu: Add Actor Performance / Import Audio / Record Audio / Import Video. Choosing\n",
        " * Root menu: Add Actor Performance / Import Audio / Import Video. Choosing\n",
    )
    replace(
        base + "studio/timeline/ActorPerformancePicker.kt",
        "    onRecordAudio: () -> Unit = {},\n",
        "",
    )
    replace(
        base + "studio/timeline/ActorPerformancePicker.kt",
        "                onRecordAudio = {\n                    onRecordAudio()\n                    closeMenu()\n                },\n",
        "",
    )
    replace(
        base + "studio/editor/EditorBottomBarSlot.kt",
        "                onRecordAudio = closeThen { commands.pickers.recordAudio() },\n",
        "",
    )

    pickers = base + "studio/editor/EditorMediaPickers.kt"
    for anchor in (
        "import android.Manifest\n",
        "import android.content.Context\n",
        "import android.content.pm.PackageManager\n",
        "import androidx.compose.ui.platform.LocalContext\n",
        "import androidx.core.content.ContextCompat\n",
    ):
        replace(pickers, anchor, "")
    replace(pickers, "    private val context: Context,\n", "")
    replace(
        pickers,
        "    private val recordPermission: ManagedActivityResultLauncher<String, Boolean],\n    private val onRecord: () -> Unit,\n",
        "",
    )
    replace(
        pickers,
        "    fun recordAudio() {\n        val permission = Manifest.permission.RECORD_AUDIO\n        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED\n        if (granted) onRecord() else recordPermission.launch(permission)\n    }\n",
        "",
    )
    replace(
        pickers,
        "    val recordPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->\n        if (granted) {\n            ui.panels.showRecordAudioDialog = true\n        } else {\n            messages.audioError = UiText.Resource(R.string.editor_mic_permission)\n        }\n    }\n    return EditorMediaPickers(LocalContext.current, background, frameImage, audio, video, recordPermission) {\n        ui.panels.showRecordAudioDialog = true\n    }",
        "    return EditorMediaPickers(background, frameImage, audio, video)",
    )

    test = "modules/presentation/src/androidTest/java/com/donnclab/kinetiframe/presentation/studio/timeline/CanvasFirstStudioTest.kt"
    replace(
        test,
        "AssetSourceActions({}, { imported = true }, {}, {}, {})",
        "AssetSourceActions({}, { imported = true }, {}, {})",
    )
    replace(
        test,
        '        compose.onNodeWithContentDescription("Record audio").assertExists()\n',
        '        compose.onNodeWithContentDescription("Record audio").assertDoesNotExist()\n',
    )
    replace(
        "app/src/main/AndroidManifest.xml",
        '    <!-- In-app voice-over/audio recording for the timeline audio tracks (see AudioManager). -->\n    <uses-permission android:name="android.permission.RECORD_AUDIO" />\n',
        "",
    )

    for source in (
        base + "studio/editor/VoiceOverFlow.kt",
        base + "studio/editor/VoiceOverRecorderDialog.kt",
        base + "studio/editor/VoiceOverTrimDialog.kt",
    ):
        delete(source)

    pickers_content = (KINETIFRAME / pickers).read_text(encoding="utf-8")
    app_manifest = (KINETIFRAME / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    sflip_manifest = (ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    menu = (KINETIFRAME / (base + "studio/timeline/TimelineAssetSourceMenu.kt")).read_text(encoding="utf-8")
    if "importAudio()" not in pickers_content:
        raise RuntimeError("Audio import was removed.")
    if "audio/*" not in pickers_content:
        raise RuntimeError("Audio picker was removed.")
    if "RECORD_AUDIO" in app_manifest or "RECORD_AUDIO" in sflip_manifest:
        raise RuntimeError("KinetiFrame or Sflip still requests microphone permission.")
    if "Record audio" in menu:
        raise RuntimeError("Voice-over menu entry remains.")


if __name__ == "__main__":
    main()

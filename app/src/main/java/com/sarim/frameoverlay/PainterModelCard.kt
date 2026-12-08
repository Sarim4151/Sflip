package com.sarim.frameoverlay

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sarim.frameoverlay.generation.LocalPainterModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Install and self-test the on-device painting model (zipped MediaPipe-converted SD 1.5 folder). */
@Composable
fun PainterModelCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var status by remember {
        mutableStateOf(
            LocalPainterModel.inspect(LocalPainterModel.modelDir(context)).problem
                ?: "Painting model installed. Run the test to check it on this phone.",
        )
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        status = "Unpacking painting model (about 2 GB, takes a few minutes)..."
        scope.launch {
            status = try {
                val check = withContext(Dispatchers.IO) {
                    LocalPainterModel.unload()
                    context.contentResolver.openInputStream(uri)?.use { LocalPainterModel.installFromZip(it, context.filesDir) }
                        ?: error("Could not read the selected file.")
                }
                check.problem ?: "Installed: ${check.binFiles} weight files, ${check.totalBytes / 1_000_000} MB. Now run the test."
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                "Install failed: ${t.message}"
            } finally {
                busy = false
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("On-device painting model", style = MaterialTheme.typography.titleSmall)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { picker.launch(arrayOf("application/zip", "*/*")) }) {
                Text("Choose painting model .zip")
            }
            OutlinedButton(
                enabled = !busy && LocalPainterModel.isInstalled(context),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    busy = true
                    status = "Painting a test picture on this phone..."
                    scope.launch {
                        status = try {
                            withContext(Dispatchers.Default) { LocalPainterModel.selfTest(context) }
                        } catch (c: CancellationException) {
                            throw c
                        } catch (t: Throwable) {
                            "Painting model test failed: ${t.message}"
                        } finally {
                            withContext(Dispatchers.Default) { LocalPainterModel.unload() }
                            busy = false
                        }
                    }
                },
            ) { Text("Test painting model") }
        }
    }
}

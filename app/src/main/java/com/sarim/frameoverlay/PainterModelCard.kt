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
import androidx.compose.material3.OutlinedTextField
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
import com.sarim.frameoverlay.generation.LaptopPainter
import com.sarim.frameoverlay.generation.LocalPainterModel
import com.sarim.frameoverlay.generation.SflipStyle
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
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
    val savedLaptop = remember { LaptopPainter.load(context) }
    var laptopAddress by remember { mutableStateOf(savedLaptop?.address.orEmpty()) }
    var laptopCode by remember { mutableStateOf(savedLaptop?.code.orEmpty()) }
    var laptopStatus by remember {
        mutableStateOf(
            if (savedLaptop == null) "Phone-only: no laptop paired. Optional: run tools/sflip_painter_server.py on your laptop."
            else "Laptop paired at ${savedLaptop.address}. Sflip uses it when it is on, else the phone model.",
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

            Text("Laptop painter (optional, faster)", style = MaterialTheme.typography.titleSmall)
            Text(laptopStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = laptopAddress, onValueChange = { laptopAddress = it }, singleLine = true,
                label = { Text("Laptop address, e.g. 192.168.1.20:8765") }, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = laptopCode, onValueChange = { laptopCode = it }, singleLine = true,
                label = { Text("Pairing code") }, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val config = laptopAddress.takeIf { it.isNotBlank() }?.let { LaptopPainter.Config(it, laptopCode) }
                    LaptopPainter.save(context, config)
                    if (config == null) {
                        laptopStatus = "Laptop unpaired. Phone-only mode."
                        return@OutlinedButton
                    }
                    busy = true
                    laptopStatus = "Checking the laptop..."
                    scope.launch {
                        laptopStatus = try {
                            "Laptop OK: ${withContext(Dispatchers.IO) { LaptopPainter.readiness(config) }}. Saved."
                        } catch (c: CancellationException) {
                            throw c
                        } catch (t: Throwable) {
                            "Saved, but ${t.message}. Sflip will use the phone model until the laptop answers."
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(if (laptopAddress.isBlank()) "Use phone only" else "Save and test laptop") }
        }
    }
}

/** Picks the animation generator: Cinematic Gouache or Whimsical Storybook Cartoon. */
@Composable
fun StyleChooser() {
    val context = LocalContext.current
    var style by remember { mutableStateOf(SflipStyle.load(context)) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Animation style", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SflipStyle.entries.forEach { option ->
                FilterChip(
                    selected = style == option,
                    onClick = { style = option; SflipStyle.save(context, option) },
                    label = { Text(option.displayName) },
                )
            }
        }
    }
}

/** System 1: shows words Sflip could not draw and lets the owner teach "draw X like Y". Lessons are versioned. */
@Composable
fun TeachSflipCard() {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    remember { com.sarim.frameoverlay.parser.WordLessons.load(context); 0 }
    val lessons = com.sarim.frameoverlay.parser.WordLessons
    var word by remember { mutableStateOf("") }
    var like by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    // Lessons live outside Compose state; bumping tick redraws the card after a change.
    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) { androidx.compose.runtime.key(tick) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Teach Sflip new words (v${lessons.version})", style = MaterialTheme.typography.titleSmall)
            val misses = lessons.misses.entries.sortedByDescending { it.value }.take(8)
            Text(if (misses.isEmpty()) "No unknown words yet." else "Could not draw: " + misses.joinToString { "${it.key} (${it.value}x)" })
            OutlinedTextField(value = word, onValueChange = { word = it }, label = { Text("New word, e.g. helicopter") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = like, onValueChange = { like = it }, label = { Text("Draw it like, e.g. rocket") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    message = runCatching { lessons.approve(word, like); lessons.save(context); "Learned: $word looks like $like (experimental until a story with it passes the checks)." }
                        .getOrElse { "Not saved: ${it.message}" }
                    word = ""; like = ""; tick++
                }) { Text("Teach") }
                OutlinedButton(enabled = lessons.version > 0, onClick = {
                    lessons.rollback(lessons.history.lastOrNull { it.action != "rollback" }?.version?.minus(1) ?: 0)
                    lessons.save(context); message = "Undid the last lesson."; tick++
                }) { Text("Undo last") }
            }
            lessons.lessons.values.forEach { l -> Text("${l.word} -> ${l.like}${l.heightM?.let { " (%.2f m)".format(java.util.Locale.ROOT, it) } ?: ""}: ${l.status.name.lowercase()}, ${l.source}") }
            if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall)
        }
    } }
}

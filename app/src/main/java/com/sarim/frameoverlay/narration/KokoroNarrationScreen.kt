package com.sarim.frameoverlay.narration

import android.media.MediaPlayer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Composable
fun KokoroNarrationScreen(
    studioScript: String,
    animationFps: Int,
    animationFrameCount: Int,
    isImporting: Boolean = false,
    onOperationBusyChanged: (Boolean) -> Unit = {},
    onNarrationReady: (List<NarrationSegmentFile>?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val modelStore = remember(context) { KokoroModelStore(context) }
    val engine = remember(context) { KokoroNarrationEngine(context) }
    val engineMutex = remember(engine) { Mutex() }
    val player = remember(context) { KokoroPreviewPlayer() }

    var variant by remember { mutableStateOf(KokoroModelVariant.GPU) }
    var modelFile by remember { mutableStateOf<File?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var isLoadingEngine by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf(emptyList<com.google.mediapipe.tasks.audio.texttospeech.VoiceInfo>()) }
    var selectedVoiceId by remember { mutableStateOf(KokoroNarrationEngine.DEFAULT_VOICE) }
    var narrationText by remember { mutableStateOf(studioScript) }
    var isSynthesizing by remember { mutableStateOf(false) }
    var isChunking by remember { mutableStateOf(false) }
    var previewFile by remember { mutableStateOf<File?>(null) }
    var previewDuration by remember { mutableStateOf<Double?>(null) }
    var voiceAuditionFile by remember { mutableStateOf<File?>(null) }
    var isAuditioning by remember { mutableStateOf(false) }
    var wordTimings by remember { mutableStateOf(emptyList<EstimatedNarrationWordTiming>()) }
    var audioSampleRateHz by remember { mutableStateOf(0) }
    var audioSampleCount by remember { mutableStateOf(0L) }
    var alignedWordFrames by remember { mutableStateOf(emptyList<AlignedNarrationWord>()) }
    var frameAlignmentError by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val canChangeModel = NarrationInteractionPolicy.canChangeModel(
        isDownloading = isDownloading,
        isLoadingEngine = isLoadingEngine,
        isSynthesizing = isSynthesizing,
        isAuditioning = isAuditioning,
        isChunking = isChunking,
        isImporting = isImporting
    )

    LaunchedEffect(variant) {
        engineMutex.withLock { engine.close() }
        player.stop()
        voices = emptyList()
        voiceAuditionFile = null
        previewFile = null
        previewDuration = null
        wordTimings = emptyList()
        audioSampleRateHz = 0
        audioSampleCount = 0L
        alignedWordFrames = emptyList()
        frameAlignmentError = null
        errorMessage = null
        onNarrationReady(null)
        modelFile = withContext(Dispatchers.IO) { modelStore.installedModel(variant) }
    }

    LaunchedEffect(studioScript) {
        narrationText = studioScript
        previewFile = null
        previewDuration = null
        wordTimings = emptyList()
        audioSampleRateHz = 0
        audioSampleCount = 0L
        alignedWordFrames = emptyList()
        frameAlignmentError = null
        player.stop()
        isPlaying = false
        onNarrationReady(null)
    }

    LaunchedEffect(wordTimings, audioSampleRateHz, audioSampleCount, animationFps, animationFrameCount) {
        if (wordTimings.isEmpty() || audioSampleRateHz <= 0 || audioSampleCount <= 0L || animationFrameCount <= 0) {
            alignedWordFrames = emptyList()
            frameAlignmentError = null
        } else {
            runCatching {
                alignModelWordTimingsToFrames(
                    wordTimings = wordTimings,
                    sampleRateHz = audioSampleRateHz,
                    sampleCount = audioSampleCount,
                    animationFps = animationFps,
                    animationFrameCount = animationFrameCount
                )
            }.onSuccess { aligned ->
                alignedWordFrames = aligned.words
                frameAlignmentError = null
            }.onFailure { error ->
                alignedWordFrames = emptyList()
                frameAlignmentError = error.message ?: "Frame timing could not be mapped"
            }
        }
    }

    DisposableEffect(engine, player, engineMutex) {
        onDispose {
            player.close()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                engineMutex.withLock { engine.close() }
            }
        }
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Offline English Narration", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Generate a natural English voice track from the approved Studio script. The model is downloaded once; synthesis runs locally after installation.",
            style = MaterialTheme.typography.bodyMedium
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("1. Choose the on-device model", style = MaterialTheme.typography.titleMedium)
                Text("Kokoro-82M • approximately 295 MB • 24 kHz PCM • multiple English voices")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = variant == KokoroModelVariant.GPU,
                        onClick = { if (canChangeModel) variant = KokoroModelVariant.GPU },
                        enabled = canChangeModel,
                        label = { Text("GPU") }
                    )
                    FilterChip(
                        selected = variant == KokoroModelVariant.CPU,
                        onClick = { if (canChangeModel) variant = KokoroModelVariant.CPU },
                        enabled = canChangeModel,
                        label = { Text("CPU fallback") }
                    )
                }
                Text(
                    if (variant == KokoroModelVariant.GPU)
                        "Uses the phone-optimized GPU vocoder. If the GPU delegate cannot initialize on this device, select the CPU bundle."
                    else
                        "Uses the CPU-compatible bundle. Choose this if the GPU delegate is unavailable.",
                    style = MaterialTheme.typography.bodySmall
                )

                when {
                    isDownloading -> {
                        CircularProgressIndicator()
                        Text("Downloading model: ${(downloadProgress * 100f).toInt()}%")
                    }
                    modelFile != null -> Text("Model installed and file size verified.", color = MaterialTheme.colorScheme.primary)
                    else -> Text("Model not installed. Download is required once; no model is bundled in the APK.")
                }

                Button(
                    enabled = !isDownloading && !isLoadingEngine && modelFile == null,
                    onClick = {
                        scope.launch {
                            isDownloading = true
                            onOperationBusyChanged(true)
                            try {
                                downloadProgress = 0f
                                errorMessage = null
                                runCatching {
                                    modelStore.download(variant) { progress ->
                                        scope.launch(Dispatchers.Main) { downloadProgress = progress.fraction }
                                    }
                                }.onSuccess { file ->
                                    modelFile = file
                                }.onFailure { error ->
                                    errorMessage = error.message ?: "Model download failed"
                                }
                            } finally {
                                isDownloading = false
                                onOperationBusyChanged(false)
                            }
                        }
                    }
                ) { Text("Download Kokoro model") }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("2. Load and choose narrator", style = MaterialTheme.typography.titleMedium)
                Text("Loading initializes the local inference engine. Keep one voice selected for consistent narration throughout a project.")
                Button(
                    enabled = modelFile != null && !isLoadingEngine && !isDownloading && !isSynthesizing && !isAuditioning && !isChunking && !isImporting,
                    onClick = {
                        val file = modelFile ?: return@Button
                        scope.launch {
                            isLoadingEngine = true
                            onOperationBusyChanged(true)
                            try {
                                player.stop()
                                isPlaying = false
                                voiceAuditionFile = null
                                previewFile = null
                                previewDuration = null
                                wordTimings = emptyList()
                                audioSampleRateHz = 0
                                audioSampleCount = 0L
                                alignedWordFrames = emptyList()
                                frameAlignmentError = null
                                onNarrationReady(null)
                                errorMessage = null
                                runCatching {
                                    engineMutex.withLock { withContext(Dispatchers.Default) { engine.initialize(file, variant) } }
                                }.onSuccess { available ->
                                    voices = available
                                    selectedVoiceId = available.firstOrNull {
                                        it.voiceId == KokoroNarrationEngine.DEFAULT_VOICE
                                    }?.voiceId ?: available.first().voiceId
                                    voiceAuditionFile = null
                                }.onFailure { error ->
                                    errorMessage = error.message ?: "Could not initialize Kokoro"
                                }
                            } finally {
                                isLoadingEngine = false
                                onOperationBusyChanged(false)
                            }
                        }
                    }
                ) {
                    if (isLoadingEngine) CircularProgressIndicator() else Text(if (voices.isEmpty()) "Load voice engine" else "Reload voice engine")
                }
                if (voices.isNotEmpty()) {
                    Text("Available English voices", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        voices.forEach { voice ->
                            FilterChip(
                                selected = selectedVoiceId == voice.voiceId,
                                onClick = {
                                    if (selectedVoiceId != voice.voiceId) {
                                        selectedVoiceId = voice.voiceId
                                        voiceAuditionFile = null
                                        previewFile = null
                                        previewDuration = null
                                        wordTimings = emptyList()
                                        audioSampleRateHz = 0
                                        audioSampleCount = 0L
                                        alignedWordFrames = emptyList()
                                        frameAlignmentError = null
                                        player.stop()
                                        isPlaying = false
                                        onNarrationReady(null)
                                    }
                                },
                                enabled = !isLoadingEngine && !isSynthesizing && !isAuditioning && !isChunking && !isImporting,
                                label = { Text(voice.displayName.ifBlank { voice.voiceId }) }
                            )
                        }
                    }
                    Text("Selected voice ID: $selectedVoiceId", style = MaterialTheme.typography.bodySmall)
                    Button(
                        enabled = voices.isNotEmpty() && !isLoadingEngine && !isAuditioning && !isSynthesizing && !isChunking && !isImporting,
                        onClick = {
                            val voiceId = selectedVoiceId
                            scope.launch {
                                isAuditioning = true
                                onOperationBusyChanged(true)
                                try {
                                    errorMessage = null
                                    voiceAuditionFile = null
                                    player.stop()
                                    isPlaying = false
                                    runCatching {
                                        val result = engineMutex.withLock { engine.synthesize(KokoroNarrationEngine.VOICE_AUDITION_TEXT, voiceId) }
                                        withContext(Dispatchers.IO) {
                                            val directory = File(context.filesDir, "narration/auditions").apply { mkdirs() }
                                            val safeVoiceId = voiceId.replace(Regex("[^A-Za-z0-9_-]"), "_")
                                            val output = File(directory, "kokoro_$safeVoiceId.wav")
                                            Pcm16WavWriter.write(output, result.samples, result.sampleRateHz)
                                            output
                                        }
                                    }.onSuccess { file ->
                                        voiceAuditionFile = file
                                    }.onFailure { error ->
                                        errorMessage = error.message ?: "Voice audition failed"
                                    }
                                } finally {
                                    isAuditioning = false
                                    onOperationBusyChanged(false)
                                }
                            }
                        }
                    ) {
                        if (isAuditioning) CircularProgressIndicator() else Text("Audition selected voice")
                    }
                    Text(
                        "Sample text: ${KokoroNarrationEngine.VOICE_AUDITION_TEXT}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    voiceAuditionFile?.let { sample ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                runCatching {
                                    player.play(sample) { isPlaying = false }
                                    isPlaying = true
                                }.onFailure { errorMessage = it.message ?: "Voice sample playback failed" }
                            }) { Text("Play voice sample") }
                            OutlinedButton(onClick = {
                                player.stop()
                                isPlaying = false
                            }, enabled = isPlaying) { Text("Stop") }
                        }
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("3. Prepare narration", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = narrationText,
                    enabled = !isSynthesizing && !isAuditioning && !isChunking && !isImporting,
                    onValueChange = {
                        narrationText = it
                        previewFile = null
                        previewDuration = null
                        wordTimings = emptyList()
                        audioSampleRateHz = 0
                        audioSampleCount = 0L
                        alignedWordFrames = emptyList()
                        frameAlignmentError = null
                        player.stop()
                        isPlaying = false
                        onNarrationReady(null)
                    },
                    label = { Text("Editable narration script") },
                    minLines = 5,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Review the wording before synthesis. This screen uses the Studio script as its starting text; it does not invent narration.", style = MaterialTheme.typography.bodySmall)
                Button(
                    enabled = voices.isNotEmpty() && narrationText.isNotBlank() && !isLoadingEngine && !isSynthesizing && !isAuditioning && !isChunking && !isImporting,
                    onClick = {
                        scope.launch {
                            isSynthesizing = true
                            onOperationBusyChanged(true)
                            try {
                                player.stop()
                                isPlaying = false
                                onNarrationReady(null)
                                previewFile = null
                                previewDuration = null
                                wordTimings = emptyList()
                                audioSampleRateHz = 0
                                audioSampleCount = 0L
                                alignedWordFrames = emptyList()
                                frameAlignmentError = null
                                errorMessage = null
                                runCatching {
                                    val result = engineMutex.withLock { engine.synthesize(narrationText, selectedVoiceId) }
                                    val file = withContext(Dispatchers.IO) {
                                        val directory = File(context.filesDir, "narration").apply { mkdirs() }
                                        val output = File(directory, "kokoro_preview.wav")
                                        Pcm16WavWriter.write(output, result.samples, result.sampleRateHz)
                                        output
                                    }
                                    result to file
                                }.onSuccess { (result, file) ->
                                    previewFile = file
                                    onNarrationReady(listOf(NarrationSegmentFile(narrationText, file)))
                                    previewDuration = result.durationSeconds
                                    wordTimings = result.wordTimingEstimates
                                    audioSampleRateHz = result.sampleRateHz
                                    audioSampleCount = result.sampleCount
                                }.onFailure { error ->
                                    errorMessage = error.message ?: "Narration synthesis failed"
                                }
                            } finally {
                                isSynthesizing = false
                                onOperationBusyChanged(false)
                            }
                        }
                    }
                ) {
                    if (isSynthesizing) CircularProgressIndicator() else Text("Generate narration preview")
                }
            }
        }

        previewFile?.let { file ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Generated audio", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Duration: ${"%.2f".format(previewDuration ?: 0.0)} seconds • 24 kHz mono WAV",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            runCatching {
                                player.play(file) { isPlaying = false }
                                isPlaying = true
                            }.onFailure { errorMessage = it.message ?: "Playback failed" }
                        }) { Text("Play preview") }
                        OutlinedButton(onClick = {
                            player.stop()
                            isPlaying = false
                        }, enabled = isPlaying) { Text("Stop") }
                    }
                    Text(
                        "Model-provided word timestamps: ${wordTimings.size}. They are provisional and should be reviewed; this does not generate lip-sync poses automatically.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (animationFrameCount > 0 && wordTimings.isNotEmpty()) {
                        Text(
                            "Frame timing preview at ${animationFps} fps (the timeline is extended to cover the full narration when needed):",
                            style = MaterialTheme.typography.bodySmall
                        )
                        frameAlignmentError?.let { warning ->
                            Text(warning, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        alignedWordFrames.take(12).forEach { timing ->
                            Text(
                                "${timing.text}: frames ${timing.startFrame}–${timing.endFrameExclusive - 1}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else if (animationFrameCount <= 0) {
                        Text("Generate an animation to preview narration timing against its frames.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        NarrationChunksCard(
            narrationText = narrationText,
            voiceId = selectedVoiceId,
            engine = engine,
            engineMutex = engineMutex,
            context = context,
            enabled = voices.isNotEmpty() && !isLoadingEngine && !isSynthesizing && !isAuditioning && !isImporting,
            onBusyChange = {
                isChunking = it
                onOperationBusyChanged(it)
            },
            onNarrationReady = onNarrationReady
        )

        errorMessage?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    }
}

private class KokoroPreviewPlayer : AutoCloseable {
    private var mediaPlayer: MediaPlayer? = null

    fun play(file: File, onComplete: () -> Unit) {
        stop()
        require(file.isFile) { "Preview audio file does not exist" }
        val next = MediaPlayer()
        mediaPlayer = next
        next.setDataSource(file.absolutePath)
        next.setOnPreparedListener { it.start() }
        next.setOnCompletionListener {
            it.release()
            if (mediaPlayer === it) mediaPlayer = null
            onComplete()
        }
        next.setOnErrorListener { player, _, _ ->
            player.release()
            if (mediaPlayer === player) mediaPlayer = null
            onComplete()
            true
        }
        next.prepareAsync()
    }

    fun stop() {
        val current = mediaPlayer ?: return
        mediaPlayer = null
        runCatching { current.stop() }
        current.release()
    }

    override fun close() = stop()
}


private data class NarrationChunkState(
    val text: String,
    val file: File? = null,
    val durationSeconds: Double? = null,
    val wordTimingCount: Int = 0,
    val generating: Boolean = false,
    val error: String? = null
)

@Composable
private fun NarrationChunksCard(
    narrationText: String,
    voiceId: String,
    engine: KokoroNarrationEngine,
    engineMutex: Mutex,
    context: android.content.Context,
    enabled: Boolean,
    onBusyChange: (Boolean) -> Unit,
    onNarrationReady: (List<NarrationSegmentFile>?) -> Unit
) {
    val scope = rememberCoroutineScope()
    val player = remember { KokoroPreviewPlayer() }
    var chunks by remember { mutableStateOf(emptyList<NarrationChunkState>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun publish() {
        if (chunks.isNotEmpty() && chunks.all { it.file?.isFile == true }) {
            onNarrationReady(chunks.map { NarrationSegmentFile(it.text, requireNotNull(it.file)) })
        } else onNarrationReady(null)
    }
    suspend fun synthesize(index: Int, text: String): NarrationChunkState {
        val result = engineMutex.withLock { engine.synthesize(text, voiceId) }
        val output = withContext(Dispatchers.IO) {
            val directory = File(context.filesDir, "narration/segments").apply { mkdirs() }
            File(directory, "segment_" + (index + 1) + "_" + System.nanoTime() + ".wav").also {
                Pcm16WavWriter.write(it, result.samples, result.sampleRateHz)
            }
        }
        return NarrationChunkState(text, output, result.durationSeconds, result.wordTimingEstimates.size)
    }
    LaunchedEffect(narrationText, voiceId) {
        val obsolete = chunks.mapNotNull { it.file }
        chunks = emptyList()
        error = null
        player.stop()
        onNarrationReady(null)
        withContext(Dispatchers.IO) {
            NarrationChunkFileCleanup.delete(obsolete, File(context.filesDir, "narration/segments"))
        }
    }
    DisposableEffect(player) { onDispose { player.close() } }

    val sentences = NarrationSegmenter.split(narrationText)
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Sentence-by-sentence generation", style = MaterialTheme.typography.titleMedium)
            Text(sentences.size.toString() + " segments detected. Each becomes a separate editable audio clip.")
            Button(enabled = enabled && !busy && sentences.isNotEmpty(), onClick = {
                scope.launch {
                    busy = true
                    onBusyChange(true)
                    try {
                        error = null
                        player.stop()
                        onNarrationReady(null)
                        val obsolete = chunks.mapNotNull { it.file }
                        chunks = sentences.map { NarrationChunkState(it) }
                        withContext(Dispatchers.IO) {
                            NarrationChunkFileCleanup.delete(obsolete, File(context.filesDir, "narration/segments"))
                        }
                        for (index in sentences.indices) {
                            chunks = chunks.toMutableList().also { it[index] = it[index].copy(generating = true) }
                            val result = runCatching { synthesize(index, sentences[index]) }
                            if (result.isSuccess) {
                                chunks = chunks.toMutableList().also { it[index] = result.getOrThrow() }
                            } else {
                                chunks = chunks.toMutableList().also {
                                    it[index] = it[index].copy(generating = false, error = result.exceptionOrNull()?.message ?: "Synthesis failed")
                                }
                                error = "Segment " + (index + 1) + " failed. Regenerate it before importing."
                                break
                            }
                        }
                        publish()
                    } finally {
                        busy = false
                        onBusyChange(false)
                    }
                }
            }) { if (busy) CircularProgressIndicator() else Text("Generate " + sentences.size + " separate clips") }
            chunks.forEachIndexed { index, chunk ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Segment " + (index + 1), style = MaterialTheme.typography.titleSmall)
                    Text(chunk.text)
                    when {
                        chunk.generating -> Text("Generating…")
                        chunk.file != null -> Text("Ready • " + "%.2f".format(chunk.durationSeconds ?: 0.0) + " s • " + chunk.wordTimingCount + " provisional word timings", style = MaterialTheme.typography.bodySmall)
                        chunk.error != null -> Text(chunk.error, color = MaterialTheme.colorScheme.error)
                        else -> Text("Not generated", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = chunk.file != null && !busy, onClick = {
                            val file = chunk.file ?: return@OutlinedButton
                            runCatching { player.play(file) {} }.onFailure { error = it.message ?: "Playback failed" }
                        }) { Text("Play") }
                        OutlinedButton(enabled = enabled && !busy, onClick = {
                            scope.launch {
                                busy = true
                                onBusyChange(true)
                                try {
                                    onNarrationReady(null)
                                    player.stop()
                                    chunks = chunks.toMutableList().also { it[index] = it[index].copy(generating = true, error = null) }
                                    val result = runCatching { synthesize(index, chunk.text) }
                                    if (result.isSuccess) {
                                        chunks = chunks.toMutableList().also { it[index] = result.getOrThrow() }
                                        withContext(Dispatchers.IO) {
                                            NarrationChunkFileCleanup.delete(listOfNotNull(chunk.file), File(context.filesDir, "narration/segments"))
                                        }
                                        publish()
                                    } else {
                                        chunks = chunks.toMutableList().also {
                                            it[index] = it[index].copy(generating = false, error = result.exceptionOrNull()?.message ?: "Regeneration failed")
                                        }
                                        error = "Could not regenerate segment " + (index + 1)
                                    }
                                } finally {
                                    busy = false
                                    onBusyChange(false)
                                }
                            }
                        }) { Text("Regenerate") }
                    }
                }
                if (index != chunks.lastIndex) HorizontalDivider()
            }
            Text("Word timings are model estimates, not verified lip-sync. Regenerating one segment leaves the other segment WAVs unchanged.", style = MaterialTheme.typography.bodySmall)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
}

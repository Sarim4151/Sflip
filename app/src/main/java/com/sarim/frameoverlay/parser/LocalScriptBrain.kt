package com.sarim.frameoverlay.parser

import android.content.ComponentCallbacks2
import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.SflipDiagnostics
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive


/**
 * Small adapter boundary so inference completion, timeout and cancellation can be tested
 * without loading a native model in JVM unit tests.
 */
private const val LOCAL_SCRIPT_MAX_INFERENCE_OUTPUT_TOKENS = 16_384

internal interface LocalScriptInferenceCallback {
    fun onChunk(text: String)
    fun onComplete()
    fun onFailure(error: Throwable)
}

internal interface LocalScriptInferenceSession {
    fun send(prompt: String, callback: LocalScriptInferenceCallback)
    fun cancel()
}

/**
 * Collects callback-based LiteRT-LM output. Cancellation explicitly stops native inference and
 * waits briefly for its terminal callback before the caller can close the conversation.
 */
internal suspend fun collectLocalScriptResponse(
    session: LocalScriptInferenceSession,
    prompt: String,
    timeoutMs: Long = 300_000L,
    cancelSettleMs: Long = 10_000L,
    maxResponseChars: Int = 250_000,
): String {
    require(timeoutMs > 0L && cancelSettleMs > 0L)
    require(maxResponseChars > 0)
    val terminal = CompletableDeferred<Unit>()
    val response = StringBuilder()
    val failure = AtomicReference<Throwable?>(null)

    try {
        SflipDiagnostics.log("inference", "started", mapOf("promptChars" to prompt.length, "timeoutMs" to timeoutMs, "maxResponseChars" to maxResponseChars))
        session.send(prompt, object : LocalScriptInferenceCallback {
            override fun onChunk(text: String) {
                val accepted = synchronized(response) {
                    if (response.length + text.length > maxResponseChars) {
                        false
                    } else {
                        response.append(text)
                        true
                    }
                }
                if (!accepted) {
                    failure.compareAndSet(
                        null,
                        IllegalStateException("The local model produced an oversized response. Shorten the script and try again."),
                    )
                    SflipDiagnostics.log("inference", "response_limit_exceeded", mapOf("maxResponseChars" to maxResponseChars))
                    runCatching { session.cancel() }
                }
            }

            override fun onComplete() {
                SflipDiagnostics.log("inference", "callback_completed", mapOf("responseChars" to synchronized(response) { response.length }))
                terminal.complete(Unit)
            }

            override fun onFailure(error: Throwable) {
                SflipDiagnostics.log("inference", "callback_failed", error = error)
                failure.compareAndSet(null, error)
                terminal.complete(Unit)
            }
        })
        withTimeout(timeoutMs) { terminal.await() }
    } catch (timeout: TimeoutCancellationException) {
        SflipDiagnostics.log("inference", "timed_out", mapOf("timeoutMs" to timeoutMs), timeout)
        withContext(NonCancellable) {
            runCatching { session.cancel() }
            withTimeoutOrNull(cancelSettleMs) { terminal.await() }
        }
        throw LocalModelStageException(
            stage = LocalModelStage.INFERENCE_TIMED_OUT,
            category = LocalModelFailureCategory.INFERENCE_TIMEOUT,
            message = "Local model inference timed out after ${timeoutMs / 1000} seconds and was cancelled. " +
                "This indicates a device-performance or workload timeout, not a model-compatibility verdict. Try a shorter script or a faster supported model.",
            cause = timeout,
        )
    } catch (cancelled: CancellationException) {
        SflipDiagnostics.log("inference", "cancelled", mapOf("responseChars" to synchronized(response) { response.length }))
        withContext(NonCancellable) {
            runCatching { session.cancel() }
            withTimeoutOrNull(cancelSettleMs) { terminal.await() }
        }
        throw cancelled
    }

    failure.get()?.let { throw it }
    val completed = synchronized(response) { response.toString() }
    SflipDiagnostics.log("inference", "completed", mapOf("responseChars" to completed.length))
    return completed
}

private class LiteRtConversationSession(
    private val conversation: Conversation,
) : LocalScriptInferenceSession {
    override fun send(prompt: String, callback: LocalScriptInferenceCallback) {
        conversation.sendMessageAsync(
            prompt,
            object : MessageCallback {
                override fun onMessage(message: Message) {
                    callback.onChunk(message.toString())
                }

                override fun onDone() {
                    callback.onComplete()
                }

                override fun onError(throwable: Throwable) {
                    callback.onFailure(throwable)
                }
            },
            maxOutputToken = LOCAL_SCRIPT_MAX_INFERENCE_OUTPUT_TOKENS,
        )
    }

    override fun cancel() {
        if (conversation.isAlive) {
            // LiteRT-LM documents a cancelled conversation as non-reusable. The caller releases
            // it after this callback stream settles, then creates a fresh conversation next time.
            conversation.cancelProcess()
        }
    }
}

/** Runtime compatibility status for a local `.litertlm` model file against Sflip's pinned LiteRT-LM runtime. */
enum class LocalModelCompatibility {
    COMPATIBLE,
    REQUIRES_NEWER_RUNTIME,
    UNKNOWN,
}

/** Distinct observable lifecycle states required by docs/SFLIP_CANONICAL_ANIMATION_ARCHITECTURE.md Section 8. */
enum class LocalModelStage {
    IDLE,
    FILE_SELECTED,
    FILE_VALIDATED,
    FILE_VALIDATION_FAILED,
    PROFILE_INSPECTED,
    RUNTIME_INCOMPATIBLE,
    LOADING,
    LOADED,
    LOAD_FAILED,
    SELF_TEST_RUNNING,
    SELF_TEST_PASSED,
    SELF_TEST_FAILED,
    INFERENCE_RUNNING,
    INFERENCE_COMPLETED,
    INFERENCE_TIMED_OUT,
    INFERENCE_CANCELLED,
    OUTPUT_PARSED,
    MALFORMED_MODEL_OUTPUT,
    SCHEMA_VALIDATION_FAILED,
    PLAN_VALIDATED,
    PLAN_VALIDATION_FAILED,
}

/** Explicit failure taxonomy so slow-device timeouts are never conflated with incompatibility or malformed JSON. */
enum class LocalModelFailureCategory {
    FILE_INVALID,
    RUNTIME_INCOMPATIBLE,
    NOT_ENOUGH_MEMORY,
    LOAD_FAILED,
    INFERENCE_TIMEOUT,
    CANCELLED,
    MALFORMED_OUTPUT,
    SCHEMA_INVALID,
    PLAN_INVALID,
    UNKNOWN,
}

/** Typed stage exception preserving [IllegalStateException] compatibility for existing callers and tests. */
class LocalModelStageException(
    val stage: LocalModelStage,
    val category: LocalModelFailureCategory,
    message: String,
    cause: Throwable? = null,
) : IllegalStateException(message, cause)

/** Snapshot of the current local model/runtime status for UI transparency and diagnostics. */
data class LocalModelStatusSnapshot(
    val stage: LocalModelStage,
    val profile: LocalModelProfile? = null,
    val lastFailureCategory: LocalModelFailureCategory? = null,
    val detail: String = "",
)

/** Standard on-device benchmark prompt used to measure real latency and semantic pass rate on phone hardware. */
data class LocalModelBenchmarkCase(
    val id: String,
    val label: String,
    val script: String,
    val durationSec: Float = 2.0f,
)

/** Detected metadata and runtime guidance for a local `.litertlm` bundle. */
data class LocalModelProfile(
    val fileName: String,
    val fileBytes: Long,
    val familyLabel: String,
    val quantizationLabel: String,
    val requiredRuntime: String,
    val compatibility: LocalModelCompatibility,
    val guidance: String,
) {
    val sizeMegabytes: Double get() = fileBytes.toDouble() / (1024.0 * 1024.0)
}

/**
 * Text-only, on-device script interpretation. The model produces semantic intent;
 * Sflip's local drawing engine remains the only production-artwork renderer.
 *
 * Lifecycle policy (grounded in LiteRT-LM issue #4641):
 * - Keeps the native [Engine] warm across consecutive script interpretations to avoid
 *   repeated ~15-16 s cold reloads on mobile CPU.
 * - Creates a fresh [Conversation] per request (never `Conversation.clone()`) and closes
 *   only the [Conversation] in `finally` so KV-cache history stays isolated and native heap
 *   stays flat across runs.
 * - Releases the idle [Engine] explicitly via [release] or automatically under OS memory
 *   pressure via [onTrimMemory].
 */
object LocalScriptBrain {
    const val PINNED_LITERTLM_RUNTIME = "0.20.1"
    private const val MIXED48_MIN_BYTES = 450L * 1024L * 1024L
    private const val MIXED48_MAX_BYTES = 520L * 1024L * 1024L
    private const val INT8_08B_MIN_BYTES = 880L * 1024L * 1024L
    private const val INT8_08B_MAX_BYTES = 1_060L * 1024L * 1024L

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "sflip-local-script-brain").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val mutex = Mutex()
    @Volatile
    private var engine: Engine? = null
    @Volatile
    private var loadedPath: String? = null
    @Volatile
    private var loadedProfile: LocalModelProfile? = null
    @Volatile
    private var currentStatus: LocalModelStatusSnapshot = LocalModelStatusSnapshot(LocalModelStage.IDLE)

    fun isLoaded(): Boolean = engine != null && loadedPath != null

    fun loadedModelProfile(): LocalModelProfile? = loadedProfile

    fun loadedModelPath(): String? = loadedPath

    fun statusSnapshot(): LocalModelStatusSnapshot = currentStatus

    private fun updateStage(
        stage: LocalModelStage,
        profile: LocalModelProfile? = loadedProfile,
        failureCategory: LocalModelFailureCategory? = null,
        detail: String = "",
    ) {
        currentStatus = LocalModelStatusSnapshot(
            stage = stage,
            profile = profile,
            lastFailureCategory = failureCategory,
            detail = detail,
        )
    }

    /** Classifies a local `.litertlm` file using filename hints and exact byte size ranges. */
    fun inspectModelFile(modelFile: File, displayNameHint: String? = null): LocalModelProfile {
        val name = (displayNameHint?.takeIf { it.isNotBlank() } ?: modelFile.name).trim()
        val lower = name.lowercase()
        val bytes = if (modelFile.isFile) modelFile.length() else 0L
        return when {
            "mixed48" in lower || "h1024" in lower || bytes in MIXED48_MIN_BYTES..MIXED48_MAX_BYTES ->
                LocalModelProfile(
                    fileName = name,
                    fileBytes = bytes,
                    familyLabel = "Qwen3.5-0.8B (Hadamard mixed 4/8-bit)",
                    quantizationLabel = "mixed48_h1024",
                    requiredRuntime = "0.20.0+",
                    compatibility = LocalModelCompatibility.COMPATIBLE,
                    guidance = "Supported by this build's LiteRT-LM $PINNED_LITERTLM_RUNTIME CPU runtime. " +
                        "This is the smaller mixed 4/8-bit Qwen3.5-0.8B bundle (~464 MiB / 486.5 MB). " +
                        "It is text-only; it does not provide image understanding.",
                )
            "int8" in lower || bytes in INT8_08B_MIN_BYTES..INT8_08B_MAX_BYTES ->
                LocalModelProfile(
                    fileName = name,
                    fileBytes = bytes,
                    familyLabel = "Qwen3.5-0.8B (INT8)",
                    quantizationLabel = "int8",
                    requiredRuntime = PINNED_LITERTLM_RUNTIME,
                    compatibility = LocalModelCompatibility.COMPATIBLE,
                    guidance = "Supported on this build's pinned LiteRT-LM $PINNED_LITERTLM_RUNTIME CPU runtime (~965 MB). " +
                        "Stays warm in RAM between runs until unloaded or trimmed by Android.",
                )
            else ->
                LocalModelProfile(
                    fileName = name,
                    fileBytes = bytes,
                    familyLabel = "Custom LiteRT-LM bundle",
                    quantizationLabel = "unclassified",
                    requiredRuntime = PINNED_LITERTLM_RUNTIME,
                    compatibility = LocalModelCompatibility.UNKNOWN,
                    guidance = "Custom .litertlm bundle (${"%.1f".format(bytes / (1024.0 * 1024.0))} MiB). " +
                        "Run 'Test Local Model' to verify compatibility with LiteRT-LM $PINNED_LITERTLM_RUNTIME on CPU.",
                )
        }
    }

    /**
     * Null when the phone has room for the model, else the reason (shown to the user, never silent).
     * Rule: free memory must hold the model file 1.5 times over (weights + KV cache + runtime) plus 400 MiB for the app.
     */
    fun memoryShortfall(availBytes: Long, modelBytes: Long): String? {
        val need = modelBytes + modelBytes / 2 + 400L * 1024L * 1024L
        if (availBytes >= need) return null
        return "Not enough free memory for the script model: needs about ${need / (1024 * 1024)} MiB free, the phone has " +
            "${availBytes / (1024 * 1024)} MiB. Close other apps, or use a smaller model (mixed 4/8-bit, ~465 MiB)."
    }

    /** Of the models on the phone, the biggest one that fits free memory; if none fits, the smallest (load then reports why). */
    fun chooseModel(files: List<File>, availBytes: Long): File? =
        files.filter { it.isFile }.let { ok -> ok.filter { memoryShortfall(availBytes, it.length()) == null }.maxByOrNull { it.length() } ?: ok.minByOrNull { it.length() } }

    /** Each model type keeps its own slot, so a small and a large model can both stay installed. */
    fun slotName(displayName: String?): String =
        if (displayName?.contains("int8", ignoreCase = true) == true) "script-brain-int8.litertlm" else "script-brain.litertlm"

    fun validateModelFile(modelFile: File) {
        require(modelFile.isFile && modelFile.extension.equals("litertlm", true)) {
            "Choose a valid .litertlm model file."
        }
        require(modelFile.length() >= MIN_MODEL_BYTES) {
            "The selected model file is unexpectedly small or incomplete."
        }
    }

    /**
     * Releases the warm native [Engine] when Android reports memory pressure or backgrounding,
     * provided no inference call is actively holding the mutex.
     */
    @Suppress("DEPRECATION")
    fun onTrimMemory(level: Int): Boolean {
        val shouldEvict = level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        if (!shouldEvict || !isLoaded()) return false
        executor.execute {
            if (mutex.tryLock()) {
                try {
                    if (engine != null) {
                        SflipDiagnostics.log("model", "trim_memory_evict", mapOf("level" to level))
                        runCatching { releaseLocked() }.onFailure { err ->
                            SflipDiagnostics.log("model", "trim_memory_evict_failed", mapOf("level" to level), err)
                        }
                    }
                } finally {
                    mutex.unlock()
                }
            }
        }
        return true
    }

    suspend fun loadModel(context: Context, modelFile: File, displayNameHint: String? = null): String = withContext(dispatcher) {
        mutex.withLock {
            val profile = inspectModelFile(modelFile, displayNameHint)
            SflipDiagnostics.log(
                "model",
                "load_started",
                mapOf(
                    "fileName" to modelFile.name,
                    "fileBytes" to modelFile.length(),
                    "isFile" to modelFile.isFile,
                    "profile" to profile.quantizationLabel,
                    "compatibility" to profile.compatibility.name,
                ),
            )
            try {
                validateModelFile(modelFile)
                updateStage(LocalModelStage.FILE_VALIDATED, profile, detail = "File validated (${profile.fileName}).")
            } catch (error: Throwable) {
                updateStage(LocalModelStage.FILE_VALIDATION_FAILED, profile, LocalModelFailureCategory.FILE_INVALID, error.message.orEmpty())
                SflipDiagnostics.log("model", "file_validation_failed", mapOf("fileName" to modelFile.name, "fileBytes" to modelFile.length()), error)
                throw error
            }
            updateStage(LocalModelStage.PROFILE_INSPECTED, profile, detail = profile.familyLabel)
            if (profile.compatibility == LocalModelCompatibility.REQUIRES_NEWER_RUNTIME) {
                val err = LocalModelStageException(
                    stage = LocalModelStage.RUNTIME_INCOMPATIBLE,
                    category = LocalModelFailureCategory.RUNTIME_INCOMPATIBLE,
                    message = profile.guidance,
                )
                updateStage(LocalModelStage.RUNTIME_INCOMPATIBLE, profile, LocalModelFailureCategory.RUNTIME_INCOMPATIBLE, profile.guidance)
                SflipDiagnostics.log(
                    "model",
                    "runtime_incompatible",
                    mapOf("profile" to profile.quantizationLabel, "pinnedRuntime" to PINNED_LITERTLM_RUNTIME, "requiredRuntime" to profile.requiredRuntime),
                    err,
                )
                throw err
            }
            // Memory gate: only one large model in RAM at a time, and only when the phone has room for it.
            com.sarim.frameoverlay.generation.LocalPainterModel.unload()
            val mem = android.app.ActivityManager.MemoryInfo().also {
                (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(it)
            }
            if (!isLoaded()) memoryShortfall(mem.availMem, profile.fileBytes)?.let { reason ->
                updateStage(LocalModelStage.LOAD_FAILED, profile, LocalModelFailureCategory.NOT_ENOUGH_MEMORY, reason)
                SflipDiagnostics.log("model", "not_enough_memory", mapOf("availMem" to mem.availMem, "totalMem" to mem.totalMem, "fileBytes" to profile.fileBytes))
                throw LocalModelStageException(LocalModelStage.LOAD_FAILED, LocalModelFailureCategory.NOT_ENOUGH_MEMORY, reason)
            }
            val path = modelFile.canonicalPath
            if (loadedPath == path && engine != null) {
                updateStage(LocalModelStage.LOADED, profile, detail = "Warm in RAM.")
                SflipDiagnostics.log("model", "warm_cache_hit", mapOf("fileName" to modelFile.name, "profile" to profile.quantizationLabel))
                return@withLock "On-device script brain is warm and ready (${profile.familyLabel})."
            }
            releaseLocked()
            updateStage(LocalModelStage.LOADING, profile, detail = "Initializing CPU runtime...")
            val loadStartNs = System.nanoTime()
            val candidate = Engine(
                EngineConfig(
                    modelPath = path,
                    backend = Backend.CPU(),
                    cacheDir = context.cacheDir.absolutePath,
                ),
            )
            // Initialization is a blocking native call. Run it off the UI thread, but do not
            // pretend coroutine timeout can safely interrupt JNI initialization.
            try {
                candidate.initialize()
                currentCoroutineContext().ensureActive()
                engine = candidate
                loadedPath = path
                loadedProfile = profile
                val loadMs = elapsedMs(loadStartNs)
                updateStage(LocalModelStage.LOADED, profile, detail = "Loaded in ${loadMs}ms on CPU.")
                SflipDiagnostics.log(
                    "model",
                    "load_succeeded",
                    mapOf(
                        "fileName" to modelFile.name,
                        "fileBytes" to modelFile.length(),
                        "backend" to "CPU",
                        "profile" to profile.quantizationLabel,
                        "modelLoadMs" to loadMs,
                    ),
                )
            } catch (error: Throwable) {
                if (error is CancellationException) {
                    updateStage(LocalModelStage.INFERENCE_CANCELLED, profile, LocalModelFailureCategory.CANCELLED, "Model initialization cancelled.")
                } else {
                    updateStage(LocalModelStage.LOAD_FAILED, profile, LocalModelFailureCategory.LOAD_FAILED, error.message.orEmpty())
                }
                SflipDiagnostics.log("model", "load_failed", mapOf("fileName" to modelFile.name, "fileBytes" to modelFile.length()), error)
                if (candidate.isInitialized()) {
                    runCatching { candidate.close() }
                }
                throw error
            }
            "On-device script brain loaded (${profile.familyLabel})."
        }
    }

    /** Creates an isolated fresh [Conversation] per call (never clones), always closing it in `finally`. */
    private suspend fun runFreshConversation(
        prompt: String,
        timeoutMs: Long,
        maxResponseChars: Int,
        tag: String,
    ): String {
        val activeEngine = engine
            ?: error("Load a local .litertlm script model before running inference.")
        val convStartNs = System.nanoTime()
        val freshConversation = activeEngine.createConversation(
            ConversationConfig(systemInstruction = Contents.of(SYSTEM_INSTRUCTION)),
        )
        val convCreateMs = elapsedMs(convStartNs)
        val inferStartNs = System.nanoTime()
        if (tag != "model") {
            updateStage(LocalModelStage.INFERENCE_RUNNING, detail = "Running on-device inference...")
        }
        try {
            val response = collectLocalScriptResponse(
                session = LiteRtConversationSession(freshConversation),
                prompt = prompt,
                timeoutMs = timeoutMs,
                maxResponseChars = maxResponseChars,
            )
            val inferMs = elapsedMs(inferStartNs)
            if (tag != "model") {
                updateStage(LocalModelStage.INFERENCE_COMPLETED, detail = "Inference finished in ${inferMs}ms (${response.length} chars).")
            }
            SflipDiagnostics.log(
                tag,
                "conversation_timings",
                mapOf(
                    "conversationCreateMs" to convCreateMs,
                    "inferenceMs" to inferMs,
                    "promptChars" to prompt.length,
                    "responseChars" to response.length,
                ),
            )
            return response
        } catch (stageErr: LocalModelStageException) {
            updateStage(stageErr.stage, failureCategory = stageErr.category, detail = stageErr.message.orEmpty())
            throw stageErr
        } catch (cancelled: CancellationException) {
            updateStage(LocalModelStage.INFERENCE_CANCELLED, failureCategory = LocalModelFailureCategory.CANCELLED, detail = "Inference cancelled.")
            throw cancelled
        } finally {
            runCatching { freshConversation.close() }
        }
    }

    suspend fun testLoadedModel(): String = withContext(dispatcher) {
        mutex.withLock {
            require(engine != null) { "Load a local .litertlm model before testing it." }
            updateStage(LocalModelStage.SELF_TEST_RUNNING, detail = "Running READY self-test...")
            SflipDiagnostics.log("model", "self_test_started")
            val response = try {
                runFreshConversation(
                    prompt = "Reply with exactly the single word READY. Do not explain.",
                    timeoutMs = MODEL_TEST_TIMEOUT_MS,
                    maxResponseChars = MODEL_TEST_MAX_RESPONSE_CHARS,
                    tag = "model",
                ).trim()
            } catch (error: Throwable) {
                if (error !is LocalModelStageException && error !is CancellationException) {
                    updateStage(LocalModelStage.SELF_TEST_FAILED, failureCategory = LocalModelFailureCategory.UNKNOWN, detail = error.message.orEmpty())
                }
                throw error
            }
            if (!response.contains("READY", ignoreCase = true)) {
                val msg = "The model initialized, but its test response was unexpected: ${response.take(120)}"
                updateStage(LocalModelStage.SELF_TEST_FAILED, failureCategory = LocalModelFailureCategory.MALFORMED_OUTPUT, detail = msg)
                throw LocalModelStageException(LocalModelStage.SELF_TEST_FAILED, LocalModelFailureCategory.MALFORMED_OUTPUT, msg)
            }
            updateStage(LocalModelStage.SELF_TEST_PASSED, detail = "Self-test returned READY.")
            SflipDiagnostics.log("model", "self_test_succeeded", mapOf("responseChars" to response.length))
            "Local model test passed. Model stays warm in RAM for your next run."
        }
    }

    suspend fun interpret(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): AnimationProductionPlan = withContext(dispatcher) {
        mutex.withLock {
            SflipDiagnostics.log("planner", "interpretation_started", mapOf("scriptChars" to script.length, "fps" to fps, "stageWidth" to stage.widthPx, "stageHeight" to stage.heightPx, "defaultDurationSec" to defaultDurationSec))
            require(script.isNotBlank()) { "Write an animation script first." }
            require(script.length <= MAX_SCRIPT_CHARS) {
                "This script is too long for one planning pass. Split it into scenes and try again."
            }
            require(fps in 1..60) { "FPS must be between 1 and 60." }
            require(defaultDurationSec in 0.25f..30f) { "Default scene duration is outside the supported range." }
            val response = runFreshConversation(
                prompt = buildPlanningPrompt(script, fps, stage, defaultDurationSec),
                timeoutMs = INFERENCE_TIMEOUT_MS,
                maxResponseChars = MAX_RESPONSE_CHARS,
                tag = "planner",
            )
            SflipDiagnostics.logModelOutput(response)
            SflipDiagnostics.log("planner", "inference_completed", mapOf("responseChars" to response.length))
            currentCoroutineContext().ensureActive()
            val json = try {
                extractJsonObject(response)
            } catch (error: Throwable) {
                SflipDiagnostics.log("planner", "json_extraction_failed", mapOf("responseChars" to response.length), error)
                throw error
            }
            val plan = try {
                AnimationProductionPlanJsonParser.decode(json)
            } catch (error: Throwable) {
                SflipDiagnostics.log("planner", "json_decode_failed", mapOf("jsonChars" to json.length), error)
                throw error
            }
            SflipDiagnostics.log("planner", "json_decode_succeeded", mapOf("planId" to plan.id, "scenes" to plan.scenes.size))
            try {
                AnimationProductionPlanValidator.requireValid(plan)
            } catch (error: Throwable) {
                SflipDiagnostics.log("planner", "schema_validation_failed", mapOf("planId" to plan.id, "scenes" to plan.scenes.size, "shots" to plan.shots.size, "subjects" to plan.subjects.size, "actions" to plan.actions.size), error)
                throw error
            }
            SflipDiagnostics.log("planner", "plan_schema_validation_succeeded", mapOf("planId" to plan.id, "fps" to plan.fps, "totalFrames" to plan.totalFrames))
            try {
                validateModelPlan(plan, fps, stage)
            } catch (error: Throwable) {
                SflipDiagnostics.log("planner", "model_plan_validation_failed", mapOf("planId" to plan.id, "scenes" to plan.scenes.size, "subjects" to plan.subjects.size, "actions" to plan.actions.size), error)
                throw error
            }
            SflipDiagnostics.log("planner", "plan_validation_succeeded", mapOf("planId" to plan.id, "totalFrames" to plan.totalFrames))
            plan
        }
    }

    /**
     * Uses a compact semantic scene card rather than asking a small on-device model to invent
     * every contour point and per-frame drawing primitive.
     */
    suspend fun interpretSceneCardToPlan(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): AnimationProductionPlan = withContext(dispatcher) {
        mutex.withLock {
            SflipDiagnostics.log(
                "scene_card",
                "interpretation_started",
                mapOf("scriptChars" to script.length, "fps" to fps, "stageWidth" to stage.widthPx, "stageHeight" to stage.heightPx),
            )
            require(script.isNotBlank()) { "Write an animation script first." }
            require(script.length <= MAX_SCRIPT_CHARS) {
                "This script is too long for one planning pass. Split it into scenes and try again."
            }
            require(fps in 1..60) { "FPS must be between 1 and 60." }
            require(defaultDurationSec in 0.5f..30f) { "Default scene duration is outside the supported range." }
            val response = runFreshConversation(
                prompt = buildSceneCardPrompt(script, fps, stage, defaultDurationSec),
                timeoutMs = INFERENCE_TIMEOUT_MS,
                maxResponseChars = SCENE_CARD_MAX_RESPONSE_CHARS,
                tag = "scene_card",
            )
            SflipDiagnostics.logModelOutput(response)
            SflipDiagnostics.log("scene_card", "inference_completed", mapOf("responseChars" to response.length))
            currentCoroutineContext().ensureActive()
            buildPlanFromSceneCardResponse(
                rawResponse = response,
                script = script,
                fps = fps,
                stage = stage,
                defaultDurationSec = defaultDurationSec,
            )
        }
    }

    /**
     * Pure decode -> semantic reconcile -> deterministic assembly pipeline.
     * Separated from JNI session locking so real on-device model responses can be regression-tested on JVM.
     */
    internal fun buildPlanFromSceneCardResponse(
        rawResponse: String,
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): AnimationProductionPlan {
        val extractStartNs = System.nanoTime()
        var jsonExtractMs = 0L
        var decodeMs = 0L
        val parsedCard = try {
            val json = extractJsonObject(rawResponse)
            jsonExtractMs = elapsedMs(extractStartNs)
            val decodeStartNs = System.nanoTime()
            AnimationSceneCardParser.decode(json).also {
                decodeMs = elapsedMs(decodeStartNs)
            }
        } catch (error: Throwable) {
            SflipDiagnostics.log(
                "scene_card",
                "decode_or_extract_failed",
                mapOf("responseChars" to rawResponse.length),
                error,
            )
            if (error is CancellationException) throw error
            val detail = "The selected local model returned a response Sflip could not decode. " +
                "No deterministic fallback was substituted. Choose the deterministic route explicitly or retry with a shorter script. " +
                (error.message ?: error.javaClass.simpleName)
            updateStage(LocalModelStage.MALFORMED_MODEL_OUTPUT, failureCategory = LocalModelFailureCategory.MALFORMED_OUTPUT, detail = detail)
            throw LocalModelStageException(
                stage = LocalModelStage.MALFORMED_MODEL_OUTPUT,
                category = LocalModelFailureCategory.MALFORMED_OUTPUT,
                message = detail,
                cause = error,
            )
        }

        SflipDiagnostics.log(
            "scene_card",
            "decoded",
            mapOf(
                "scenes" to parsedCard.scenes.size,
                "unsupportedCount" to parsedCard.unsupportedSubjects.size,
                "subjects" to parsedCard.scenes.flatMap { s ->
                    s.subjects.map { sub ->
                        "${sub.id}:${sub.shape.name}:${sub.color.name}:${sub.width}x${sub.height}:x=${sub.x}->${sub.keyframes.lastOrNull()?.x ?: sub.x}"
                    }
                },
            ),
        )

        if (parsedCard.unsupportedSubjects.isNotEmpty()) {
            // Never bypass explicit unsupportedSubjects reported by the model.
            return AnimationSceneCardPlanAssembler.assemble(parsedCard, fps, stage)
        }

        val reconcileStartNs = System.nanoTime()
        val normalized = AnimationSceneCardScriptNormalizer.reconcile(parsedCard, script, fps)
        val reconcileMs = elapsedMs(reconcileStartNs)
        SflipDiagnostics.log(
            "scene_card",
            "reconciled",
            mapOf(
                "repairCount" to normalized.repairs.size,
                "repairs" to normalized.repairs,
                "subjects" to normalized.card.scenes.flatMap { s ->
                    s.subjects.map { sub ->
                        "${sub.id}:${sub.shape.name}:${sub.color.name}:${sub.width}x${sub.height}:x=${sub.keyframes.firstOrNull()?.x ?: sub.x}->${sub.keyframes.lastOrNull()?.x ?: sub.x}"
                    }
                },
            ),
        )

        val assembleStartNs = System.nanoTime()
        var assembleMs = 0L
        updateStage(LocalModelStage.OUTPUT_PARSED, detail = "Decoded ${parsedCard.scenes.size} scene(s).")
        val plan = try {
            AnimationSceneCardPlanAssembler.assemble(normalized.card, fps, stage).also {
                assembleMs = elapsedMs(assembleStartNs)
            }
        } catch (error: Throwable) {
            updateStage(LocalModelStage.PLAN_VALIDATION_FAILED, failureCategory = LocalModelFailureCategory.PLAN_INVALID, detail = error.message.orEmpty())
            SflipDiagnostics.log(
                "scene_card",
                "assembly_validation_failed",
                mapOf("scenes" to parsedCard.scenes.size, "subjects" to parsedCard.scenes.sumOf { it.subjects.size }),
                error,
            )
            throw error
        }
        updateStage(LocalModelStage.PLAN_VALIDATED, detail = "Validated ${plan.totalFrames} frames across ${plan.scenes.size} scene(s).")
        SflipDiagnostics.log(
            "scene_card",
            "validated",
            mapOf(
                "scenes" to plan.scenes.size,
                "subjects" to plan.subjects.size,
                "frames" to plan.totalFrames,
                "repairsApplied" to normalized.repairs.size,
                "jsonExtractMs" to jsonExtractMs,
                "decodeMs" to decodeMs,
                "reconcileMs" to reconcileMs,
                "assembleMs" to assembleMs,
            ),
        )
        return plan
    }

    /** Three canonical prompts for real on-device benchmarking of local .litertlm bundles. */
    fun benchmarkSuite(): List<LocalModelBenchmarkCase> = listOf(
        LocalModelBenchmarkCase(
            id = "bench_vertical_bounce_negated",
            label = "Vertical bounce (negated horizontal)",
            script = "A red ball falls straight down onto a flat grey floor, bounces once, and stops. Do not move left to right. Fixed camera, 2 seconds.",
            durationSec = 2.0f,
        ),
        LocalModelBenchmarkCase(
            id = "bench_blue_box_slide",
            label = "Blue rectangular box slide",
            script = "A blue rectangular box slides from the left to the right across a flat grey floor, then stops. Fixed camera, 2 seconds.",
            durationSec = 2.0f,
        ),
        LocalModelBenchmarkCase(
            id = "bench_two_subject_interaction",
            label = "Boy walks to tree & waves",
            script = "A boy walks from the left side of the screen to a tree, stops, and waves. Fixed camera, 2 seconds.",
            durationSec = 2.0f,
        ),
    )

    /** Ultra-compact Pass-1 prompt for extracting stable cast identities from long multi-scene scripts. */
    internal fun buildCastExtractionPrompt(script: String): String = """
        Extract all visible subjects from the script as JSON only.
        Schema: {"subjects":[{"id":"<snake_id>","name":"<name>","shape":"<SHAPE>","color":"<COLOR>","styleHint":"<optional>"}]}
        Rules: assign one stable id per unique subject; never duplicate repeated mentions or pronouns; derive color and shape strictly from the script.
        SCRIPT:
        $script
    """.trimIndent()

    /**
     * Compact semantic scene-card prompt (~1.7k chars, zero literal numeric copy-bait)
     * to reduce CPU prompt-prefill latency and stop small 0.8B models from copying example coordinates.
     */
    internal fun buildSceneCardPrompt(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): String = """
        Plan a 2D frame-by-frame animation from the script. Return ONLY one valid JSON object. No markdown, comments, points, assets, or audio.
        Settings: fps=$fps, stage=${stage.widthPx}x${stage.heightPx}, defaultDurationSec=$defaultDurationSec.

        Schema:
        {"schemaVersion":1,"title":"<title>","unsupportedSubjects":[],"scenes":[{"title":"<title>","description":"<summary>","durationSeconds":<num>,"cameraIntent":"<fixed|pan_left|pan_right|zoom_in|zoom_out|wide_shot|close_up|follow>","relations":[{"subjectId":"<id>","targetId":"<id>","relation":"<relation>"}],"background":{"skyColor":"<color>","groundColor":"<color|null>","groundY":<num>},"attachments":[],"subjects":[{"id":"<snake_id>","name":"<name>","description":"<appearance>","shape":"<SHAPE>","color":"<COLOR>","x":<num>,"y":<num>,"width":<num>,"height":<num>,"motionName":"<MOTION>","motionIntent":"<beat>","direction":"<DIR>","holdAtEnd":<bool>,"keyframes":[{"progress":0.0,"x":<num>,"y":<num>},{"progress":1.0,"x":<num>,"y":<num>}]}]}]}

        Shapes: CIRCLE, RECTANGLE, ROUNDED_RECTANGLE, TRIANGLE, ELLIPSE, LINE, CURVE, ARC, PATH, POLYGON, BALL, BOX, HUMAN, ANIMAL, TREE, VEHICLE, FURNITURE, ENVIRONMENT_OBJECT, COMPOSITE.
        Colors: BLUE, RED, GREEN, GREY, LIGHT_GREY, DARK_GREY, BROWN, YELLOW, ORANGE, WHITE, BLACK, SKY_BLUE, GRASS_GREEN, SILVER, NAVY.
        Motions: move, slide, walk, run, chase, fall, bounce, roll, fly, swim, rotate, turn, scale, grow, jump, wave, sway, open_close, pick_up, place, converse, react, fall_rain, morph, follow_path, stop_and_hold, squash_and_stretch.
        DIR: STATIONARY, UP, DOWN, LEFT_TO_RIGHT, RIGHT_TO_LEFT, CLOCKWISE, COUNTER_CLOCKWISE.
        EASING: LINEAR, EASE_IN, EASE_OUT, EASE_IN_OUT, GRAVITY.

        Rules:
        - Derive EVERY color, shape, proportion, and coordinate directly from the script.
        - Keep skyColor and groundColor distinct.
        - Match rectangle aspect to the script (wider than tall unless square or tall).
        - For vertical-in-place actions (bounce, fall, jump, grow, wave, sway, converse, react), keep start x equal to end x and set direction STATIONARY unless the script explicitly requests horizontal travel. Never treat negated text ("do not move...") as requested motion.
        - For rightward travel start x < end x; for leftward travel start x > end x; set holdAtEnd true when stopping.
        - Keep recurring subject id, name, description, shape, color, width, and height identical across scenes. Never start an id with scene_bg_.
        - Use optional "actions" for sequential beats, "relations" for static spatial placement between declared subjects, and "attachments" ({childId,parentId,startProgress,endProgress}) when carrying objects.
        - Camera keyframes, when used, must contain 2..16 ordered keys covering progress 0 through 1. Do not invent camera motion for a fixed-camera script.

        SCRIPT:
        $script
    """.trimIndent()

    suspend fun release() = withContext(NonCancellable + dispatcher) {
        mutex.withLock { releaseLocked() }
    }

    private fun releaseLocked() {
        val activeEngine = engine
        engine = null
        loadedPath = null
        loadedProfile = null
        updateStage(LocalModelStage.IDLE, profile = null, detail = "Model unloaded from RAM.")
        if (activeEngine != null) {
            val startNs = System.nanoTime()
            try {
                activeEngine.close()
            } finally {
                SflipDiagnostics.log("model", "released", mapOf("releaseMs" to elapsedMs(startNs)))
            }
        }
    }

    private fun elapsedMs(startNs: Long): Long = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)

    private fun validateModelPlan(
        plan: AnimationProductionPlan,
        requestedFps: Int,
        requestedStage: AnimationStage,
    ) {
        require(plan.fps == requestedFps) { "The script plan changed the requested FPS. Re-run the interpretation." }
        require(plan.stage == requestedStage) { "The script plan changed the selected stage dimensions. Re-run the interpretation." }
        require(plan.totalFrames in 1..MAX_TOTAL_FRAMES) {
            "The local model planned too many frames. Split the script into shorter scenes."
        }
        require(plan.scenes.isNotEmpty()) { "The local model did not identify any scenes." }
        require(plan.scenes.all { it.subjectIds.isNotEmpty() }) { "Every scene must list the subjects visible in that scene." }
        require(plan.subjects.all { subject ->
            subject.drawingBlueprint?.joints?.any { it.id == "root" && it.parentId == null } == true
        }) { "Every subject needs a native vector drawing blueprint with a root joint." }
        require(plan.scenes.all { scene ->
            scene.subjectIds.any { id -> plan.subjects.any { it.id == id && it.layerRole == com.sarim.frameoverlay.model.AnimationDrawingLayerRole.BACKGROUND } }
        }) { "Every scene needs at least one BACKGROUND subject blueprint for its environment." }
        require(plan.actions.all { it.keyPoses.size >= 2 && it.keyPoses.all { pose -> pose.jointTransforms.containsKey("root") } }) {
            "Every animated action needs at least two root key poses so the drawing engine can create motion."
        }
        require(plan.subjects.all { it.animationMethod == AnimationMethod.FRAME_BY_FRAME }) {
            "The local model returned a non-frame-by-frame subject. This route accepts drawn animation only."
        }
        require(plan.actions.all { it.method == AnimationMethod.FRAME_BY_FRAME }) {
            "The local model returned a rigged action. This route accepts drawn animation only."
        }
        require(plan.assets.none { it.origin == AnimationAssetOrigin.AI_GENERATED }) {
            "The script planner must not create or request AI-generated image assets."
        }
        require(plan.cels.isEmpty()) {
            "The semantic planner must not invent image files or cel assets. Sflip's drawing engine authors artwork."
        }
        require(plan.audioClips.isEmpty()) { "Audio is imported separately; the planner must not create narration or audio assets." }
        require(plan.layers.isEmpty() && plan.cels.isEmpty()) {
            "The semantic planner must provide drawing blueprints only; Sflip creates all layers, strokes and raster cels locally."
        }
    }

    private fun buildPlanningPrompt(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): String = """
        Interpret the COMPLETE animation script as a professional 2D animation director and
        production planner. Understand the story, not isolated keywords.

        Return ONLY one valid JSON object matching Sflip AnimationProductionPlan schemaVersion 1.
        No markdown, commentary, image prompts, image files, URLs or asset paths.

        Fixed values:
        id="local_script_plan", name="Script Animation", fps=$fps,
        stage={"widthPx":${stage.widthPx},"heightPx":${stage.heightPx}},
        default scene duration=$defaultDurationSec seconds when timing is unspecified.

        Required:
        - Divide the complete story into all meaningful scenes and shots in chronological order.
        - Identify every recurring and one-scene subject: humans, animals, creatures, vehicles,
          objects, environment elements and abstract entities. Give each a stable ID and preserve identity.
        - Every scene must list all visible subject IDs in subjectIds, including static props and environment elements.
          Include at least one subject with layerRole BACKGROUND whose blueprint draws the scene environment.
        - Every subject must have a drawingBlueprint: normalized 2D vector construction from organic closed/open contours.
          Include 1..32 joints (exactly one root joint named root) and 1..64 parts. Closed parts need 4..64 normalized points;
          open parts need 2..64 points. Each part has a jointId when it moves with a joint, closed, strokeRole,
          optional fillRole plus an interior fillSeed, and depthOrder.
          Use 8..20 contour points for rounded organic silhouettes, not crude rectangles. Include face, body, limbs,
          clothing/surface details, appendages and distinctive marks appropriate to the subject kind/species.
          Coordinates are subject-local 0..1; anchorX/anchorY are stage positions and scaleX/scaleY are stage fractions.
          Use ColorRole values OUTLINE, SKY_BG, GROUND_PROP, CHARACTER, ACCENT, SKIN, HAIR, FABRIC, SHADOW,
          HIGHLIGHT, WOOD, METAL, WATER, FOLIAGE or STONE. Assign layerRole BACKGROUND, SUBJECT, FOREGROUND or EFFECT,
          and a stable drawingOrder. Each subject becomes its own editable native raster layer.
        - Describe each subject's visible appearance, species/kind, proportions, clothing/surface,
          colors, silhouette, distinguishing marks and continuity locks.
        - Resolve pronouns and references using context (he, she, it, they, the same character,
          the previously mentioned object); track who performs each action and on what.
        - Convert every visible event into timed actions with subject, direction, staging,
          interactions/contact and outcome. Do not omit intermediate story beats.
        - Include at least two meaningful key poses for every action with frame indices, visual descriptions and
          expressions; capture anticipation, contact, follow-through and recovery where relevant. Each key pose must
          include a root transform and any changed joint transforms. Transform x/y are local offsets from the joint bind
          point in subject-local normalized coordinates; rotationDegrees is local rotation; scaleX/scaleY are multipliers.
        - Capture prop interactions, environment changes, entrances/exits, occlusion and camera intent.
        - Preserve explicit timing. Use the requested FPS and stage exactly.
        - Every subject and action must use FRAME_BY_FRAME.
        - Do not create dialogue audio, narration, voice-over, music or sound effects.

        Exact schema contract — field names and nesting are mandatory:
        - Top level: schemaVersion, id, name, fps, stage, totalFrames, scenes, shots,
          subjects, assets, layers, cels, actions, audioClips.
        - Scene objects: id, title, startFrame, endFrameExclusive, subjectIds.
          NEVER use sceneId, shotId or duration as substitutes for these scene fields.
        - Shot objects are in the TOP-LEVEL shots array: id, sceneId, startFrame,
          endFrameExclusive, description, cameraIntent. Do not nest shots inside scenes.
        - Subject objects are in the TOP-LEVEL subjects array: id, name, kind, species,
          visualIdentity, animationMethod, layerRole, drawingOrder, drawingBlueprint.
        - drawingBlueprint fields: anchorX, anchorY, scaleX, scaleY, joints, parts.
          joints is an array of {id,parentId,bindX,bindY}; include exactly one root joint
          {id:"root",parentId:null,bindX:0.5,bindY:0.5}.
          parts is an array of {id,jointId,points,closed,strokeRole,fillRole,fillSeed,depthOrder}.
          points is an array of {x,y}; closed contours need at least 4 points.
          Do not put a joint object in a field named root or put jointTransforms inside the blueprint.
        - Actions are in the TOP-LEVEL actions array: id, sceneId, subjectId, startFrame,
          endFrameExclusive, actionName, motionIntent, method, keyPoses.
        - Each key pose: frameIndex, description, expression, jointTransforms.
          jointTransforms is an object keyed by joint ID; root must map to
          {x,y,rotationDegrees,scaleX,scaleY}. Do not use rootTransform or keyPos.
        - Every action must contain at least two keyPoses within its action frame range.
        - Use FRAME_BY_FRAME for every subject and action.
        - Use empty arrays for assets, layers, cels and audioClips.
        - Use unique IDs and exact references. Scene ranges must be contiguous, begin at 0,
          and end at totalFrames. At $fps fps, a 1-second scene is $fps frames, not 12 by default.
          All ranges are half-open: startFrame included, endFrameExclusive excluded.
        - The scene subjectIds must exactly reference subjects in the top-level subjects array.
        - Never invent alternate field names, nested schemas, image files, raster cels or audio.

        Ranges are half-open: startFrame included, endFrameExclusive excluded.
        IDs must be unique. All scene/shot/subject references must exist.
        Do not create cels, assets, native layers, image files or raster images. Return semantic plans and
        subject-local vector drawing blueprints. Sflip's local drawing compiler evaluates blueprints and joint
        key poses, smooths contours, creates separate subject layers, and rasterizes editable native cels.

        SCRIPT START
        $script
        SCRIPT END
    """.trimIndent()

    internal fun extractJsonObject(raw: String): String {
        val unfenced = raw.trim()
            .replace(Regex("""^```(?:json|JSON)?\s*"""), "")
            .replace(Regex("""\s*```$"""), "")
            .trim()
        val start = unfenced.indexOf('{')
        require(start >= 0) { "The local model did not return a JSON scene card or production plan." }
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until unfenced.length) {
            val char = unfenced[index]
            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
            } else {
                when (char) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return stripTrailingCommas(unfenced.substring(start, index + 1))
                    }
                }
            }
        }
        throw IllegalArgumentException("The local model returned incomplete JSON. Try again with a shorter script.")
    }

    /** Safely removes trailing commas before `}` or `]` outside quoted JSON strings. */
    private fun stripTrailingCommas(json: String): String {
        val out = StringBuilder(json.length)
        var inString = false
        var escaped = false
        var i = 0
        while (i < json.length) {
            val ch = json[i]
            if (inString) {
                out.append(ch)
                when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == '"' -> inString = false
                }
                i++
            } else if (ch == '"') {
                inString = true
                out.append(ch)
                i++
            } else if (ch == ',') {
                var look = i + 1
                while (look < json.length && json[look].isWhitespace()) look++
                if (look < json.length && (json[look] == '}' || json[look] == ']')) {
                    // Drop the trailing comma before the closing delimiter.
                    i++
                } else {
                    out.append(ch)
                    i++
                }
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    private const val MIN_MODEL_BYTES = 10L * 1024L * 1024L
    private const val MAX_SCRIPT_CHARS = 30_000
    private const val MAX_RESPONSE_CHARS = 250_000
    private const val SCENE_CARD_MAX_RESPONSE_CHARS = 60_000
    private const val MAX_TOTAL_FRAMES = 10_000
    private const val INFERENCE_TIMEOUT_MS = 300_000L
    private const val MODEL_TEST_TIMEOUT_MS = 300_000L
    private const val MODEL_TEST_MAX_RESPONSE_CHARS = 2_000

    private const val SYSTEM_INSTRUCTION = """
        You are Sflip's private on-device animation script interpreter.
        You produce accurate structured animation plans, not images.
        Never request, create, describe prompts for, or call image-generation services.
        Never invent external artwork files, asset URLs, audio, narration or voice-over.
        Preserve story chronology, subject identity, actions, timing and continuity.
        Return only valid JSON when asked for a compact scene card or production plan.
    """
}

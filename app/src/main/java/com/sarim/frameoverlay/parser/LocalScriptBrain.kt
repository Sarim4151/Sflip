package com.sarim.frameoverlay.parser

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
        throw IllegalStateException(
            "Local model inference timed out after ${timeoutMs / 1000} seconds. The inference was cancelled; try a shorter script or check the model compatibility.",
            timeout,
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

/**
 * Text-only, on-device script interpretation. The model produces semantic intent;
 * Sflip's local drawing engine remains the only production-artwork renderer.
 */
object LocalScriptBrain {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "sflip-local-script-brain").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var conversation: Conversation? = null
    private var loadedPath: String? = null

    fun validateModelFile(modelFile: File) {
        require(modelFile.isFile && modelFile.extension.equals("litertlm", true)) {
            "Choose a valid .litertlm model file."
        }
        require(modelFile.length() >= MIN_MODEL_BYTES) {
            "The selected model file is unexpectedly small or incomplete."
        }
    }

    suspend fun loadModel(context: Context, modelFile: File): String = withContext(dispatcher) {
        mutex.withLock {
            SflipDiagnostics.log("model", "load_started", mapOf("fileName" to modelFile.name, "fileBytes" to modelFile.length(), "isFile" to modelFile.isFile))
            try {
                validateModelFile(modelFile)
            } catch (error: Throwable) {
                SflipDiagnostics.log("model", "file_validation_failed", mapOf("fileName" to modelFile.name, "fileBytes" to modelFile.length()), error)
                throw error
            }
            val path = modelFile.canonicalPath
            if (loadedPath == path && engine != null && conversation != null) {
                return@withLock "On-device script brain is ready."
            }
            releaseLocked()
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
                val nextConversation = candidate.createConversation(
                    ConversationConfig(systemInstruction = Contents.of(SYSTEM_INSTRUCTION)),
                )
                engine = candidate
                conversation = nextConversation
                loadedPath = path
                SflipDiagnostics.log("model", "load_succeeded", mapOf("fileName" to modelFile.name, "fileBytes" to modelFile.length(), "backend" to "CPU"))
            } catch (error: Throwable) {
                SflipDiagnostics.log("model", "load_failed", mapOf("fileName" to modelFile.name, "fileBytes" to modelFile.length()), error)
                if (candidate.isInitialized()) {
                    runCatching { candidate.close() }
                }
                throw error
            }
            "On-device script brain loaded."
        }
    }

    suspend fun testLoadedModel(): String = withContext(dispatcher) {
        mutex.withLock {
            val activeConversation = conversation
                ?: error("Load a local .litertlm model before testing it.")
            SflipDiagnostics.log("model", "self_test_started")
            val response = collectLocalScriptResponse(
                session = LiteRtConversationSession(activeConversation),
                prompt = "Reply with exactly the single word READY. Do not explain.",
                timeoutMs = MODEL_TEST_TIMEOUT_MS,
                maxResponseChars = MODEL_TEST_MAX_RESPONSE_CHARS,
            ).trim()
            require(response.contains("READY", ignoreCase = true)) {
                "The model initialized, but its test response was unexpected: ${response.take(120)}"
            }
            SflipDiagnostics.log("model", "self_test_succeeded", mapOf("responseChars" to response.length))
            "Local model test passed. The model initialized and returned a response."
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
            val activeConversation = conversation
                ?: error("Load a local .litertlm script model before drawing from a script.")
            val response = collectLocalScriptResponse(
                session = LiteRtConversationSession(activeConversation),
                prompt = buildPlanningPrompt(script, fps, stage, defaultDurationSec),
                timeoutMs = INFERENCE_TIMEOUT_MS,
                maxResponseChars = MAX_RESPONSE_CHARS,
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
            val activeConversation = conversation
                ?: error("Load a local .litertlm script model before drawing from a script.")
            val response = collectLocalScriptResponse(
                session = LiteRtConversationSession(activeConversation),
                prompt = buildSceneCardPrompt(script, fps, stage, defaultDurationSec),
                timeoutMs = INFERENCE_TIMEOUT_MS,
                maxResponseChars = SCENE_CARD_MAX_RESPONSE_CHARS,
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
        val parsedCard = try {
            val json = extractJsonObject(rawResponse)
            AnimationSceneCardParser.decode(json)
        } catch (error: Throwable) {
            SflipDiagnostics.log(
                "scene_card",
                "decode_or_extract_failed",
                mapOf("responseChars" to rawResponse.length),
                error,
            )
            val recovered = DeterministicSceneCardFallback.tryBuildPlan(script, fps, stage, defaultDurationSec)
            if (recovered != null) {
                SflipDiagnostics.log(
                    "scene_card",
                    "deterministic_recovery_used",
                    mapOf(
                        "reason" to (error.message ?: error.javaClass.simpleName),
                        "frames" to recovered.totalFrames,
                        "subjects" to recovered.subjects.size,
                    ),
                )
                return recovered
            }
            throw error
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

        val normalized = AnimationSceneCardScriptNormalizer.reconcile(parsedCard, script, fps)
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

        val plan = try {
            AnimationSceneCardPlanAssembler.assemble(normalized.card, fps, stage)
        } catch (error: Throwable) {
            SflipDiagnostics.log(
                "scene_card",
                "assembly_validation_failed",
                mapOf("scenes" to parsedCard.scenes.size, "subjects" to parsedCard.scenes.sumOf { it.subjects.size }),
                error,
            )
            throw error
        }
        SflipDiagnostics.log(
            "scene_card",
            "validated",
            mapOf(
                "scenes" to plan.scenes.size,
                "subjects" to plan.subjects.size,
                "frames" to plan.totalFrames,
                "repairsApplied" to normalized.repairs.size,
            ),
        )
        return plan
    }

    private fun buildSceneCardPrompt(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): String = """
        You are Sflip's on-device 2D animation story planner.
        Understand the complete script, its chronology, recurring subjects and visible action beats.
        Return ONLY one compact JSON object. No markdown or commentary.

        The local drawing engine, not you, constructs vector contours and raster frames.
        Do NOT output points, vertices, joints, full production-plan JSON, image files, URLs, assets,
        image prompts, narration, dialogue audio, voice-over, music or sound effects.

        Fixed production settings: fps=$fps, stageWidth=${stage.widthPx}, stageHeight=${stage.heightPx}.
        Use $defaultDurationSec seconds for a scene whose duration is not specified.
        Split the script into chronological scenes. Preserve explicit timing and all important action beats.

        JSON schema (replace EVERY placeholder with values derived from the script — NEVER copy generic defaults):
        {
          "schemaVersion": 1,
          "title": "<short project title>",
          "unsupportedSubjects": [],
          "scenes": [{
            "title": "<short scene title>",
            "description": "<brief visual summary>",
            "durationSeconds": <number 0.5..30.0>,
            "background": {"skyColor": "<color>", "groundColor": "<color or null>", "groundY": <0.55..0.95>},
            "subjects": [{
              "id": "<snake_case_id>",
              "name": "<subject name with its color/shape>",
              "description": "<visible color, shape and proportions>",
              "shape": "<SUPPORTED_SHAPE>",
              "color": "<COLOR_FROM_SCRIPT>",
              "x": <start_x 0.05..0.95>,
              "y": <start_y 0.05..0.95>,
              "width": <width 0.02..0.85>,
              "height": <height 0.02..0.85>,
              "motionName": "<move|slide|fall|bounce|roll|rotate|scale|jump|follow_path|stop_and_hold|squash_and_stretch>",
              "motionIntent": "<what changes and direction>",
              "direction": "<LEFT_TO_RIGHT|RIGHT_TO_LEFT|UP|DOWN|CLOCKWISE|COUNTER_CLOCKWISE|STATIONARY>",
              "easing": "<LINEAR|EASE_IN|EASE_OUT|EASE_IN_OUT|GRAVITY>",
              "holdAtEnd": <true or false>,
              "keyframes": [
                {"progress": 0.0, "x": <start_x>, "y": <start_y>, "rotationDegrees": 0, "scaleX": 1, "scaleY": 1},
                {"progress": 1.0, "x": <end_x>, "y": <end_y>, "rotationDegrees": 0, "scaleX": 1, "scaleY": 1}
              ]
            }]
          }]
        }

        Supported shapes (exact enum names; Kotlin builds the actual geometry):
        - Primitives: CIRCLE, RECTANGLE, ROUNDED_RECTANGLE, TRIANGLE, ELLIPSE, LINE, CURVE, ARC, PATH, POLYGON (optional "sides": 3..16).
        - Simple stylized semantic objects: BALL, BOX, HUMAN, ANIMAL (styleHint: cat, dog, bird, fish, rabbit, horse),
          TREE (round, pine), VEHICLE (car, truck, rocket), FURNITURE (table, chair),
          ENVIRONMENT_OBJECT (door, window, road, house, roof, flower, leaf, cloud, sun, moon, hill, mountain, rock).
        - Novel simple objects: COMPOSITE with a "components" array of positioned primitive specs
          ({id, primitive, color, offsetX, offsetY, width, height, depthOrder}) plus "approximationNote".
        - Optional "depthPlane": FAR_BACKGROUND, ENVIRONMENT, MIDGROUND, SUBJECT, FOREGROUND. Optional "bounceCount": 1..4.
        - Motions: move, slide, walk, run, fall, bounce, roll, fly, swim, rotate, turn, scale, grow, jump,
          wave, sway, open_close, follow_path, stop_and_hold, squash_and_stretch, anticipation_follow_through.
        - If a script requires detailed character illustration or cannot be approximated faithfully,
          list it in unsupportedSubjects instead of faking a placeholder.

        Strict semantic rules:
        - Color: use exact ColorRole (WATER=blue, RED=red, FOLIAGE=green, STONE=grey, WOOD=brown, ACCENT=yellow/orange,
          HIGHLIGHT=white, SHADOW=black, SKY_BG=sky blue, GROUND_PROP=grass green, METAL=silver, FABRIC=dark blue,
          SKIN=peach, HAIR=dark brown) OR plain color words (BLUE, RED, GREEN, GREY, BROWN, YELLOW, ORANGE, WHITE, BLACK).
          ALWAYS match the exact color written in the script. Never default to RED for a non-red object.
        - Background separation: skyColor and groundColor MUST be distinct (e.g. skyColor "SKY_BG", groundColor "STONE" for a grey floor).
        - Proportions: for a rectangular box/RECTANGLE, width MUST be visibly larger than height (e.g. width 0.24, height 0.15)
          unless the script explicitly says "square" or "tall". Use ROUNDED_RECTANGLE only when rounded corners are requested.
        - Motion & direction:
          - Left-to-right: start x near 0.20, end x near 0.80 (start x < end x). NEVER use equal x for a slide/move/roll.
          - Right-to-left: start x near 0.80, end x near 0.20 (start x > end x).
          - If the subject stops at the end, set holdAtEnd=true and add a holding keyframe (e.g. progress 0.8 at end x, progress 1.0 at end x).
          - For a stationary subject, omit keyframes and set motionName "stop_and_hold".
          - Optional "actions" array can chain multiple sequential beats with startProgress/endProgress (0..1).
        - Keep identical id, name, description, shape, color, width and height for recurring subjects across scenes.
        - No subject ID may start with scene_bg_. Camera is fixed; if camera moves, list "camera movement" in unsupportedSubjects.
        - Output strictly valid JSON only, no markdown fences, no trailing commas.

        SCRIPT START
        $script
        SCRIPT END
    """.trimIndent()

    suspend fun release() = withContext(NonCancellable + dispatcher) {
        mutex.withLock { releaseLocked() }
    }

    private fun releaseLocked() {
        val activeConversation = conversation
        val activeEngine = engine
        conversation = null
        engine = null
        loadedPath = null

        var closeFailure: Throwable? = null
        try {
            activeConversation?.close()
        } catch (error: Throwable) {
            closeFailure = error
        }
        try {
            activeEngine?.close()
        } catch (error: Throwable) {
            if (closeFailure == null) closeFailure = error else closeFailure.addSuppressed(error)
        }
        closeFailure?.let { throw it }
    }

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
    private const val MODEL_TEST_TIMEOUT_MS = 90_000L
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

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
            val json = try {
                extractJsonObject(response)
            } catch (error: Throwable) {
                SflipDiagnostics.log("scene_card", "json_extraction_failed", mapOf("responseChars" to response.length), error)
                throw error
            }
            val card = try {
                AnimationSceneCardParser.decode(json)
            } catch (error: Throwable) {
                SflipDiagnostics.log("scene_card", "decode_failed", mapOf("jsonChars" to json.length), error)
                throw error
            }
            val normalizedCard = AnimationSceneCardScriptNormalizer.normalize(card, script)
            val plan = try {
                AnimationSceneCardPlanAssembler.assemble(normalizedCard, fps, stage)
            } catch (error: Throwable) {
                SflipDiagnostics.log(
                    "scene_card",
                    "assembly_validation_failed",
                    mapOf("scenes" to card.scenes.size, "subjects" to card.scenes.sumOf { it.subjects.size }),
                    error,
                )
                throw error
            }
            SflipDiagnostics.log(
                "scene_card",
                "validated",
                mapOf("scenes" to plan.scenes.size, "subjects" to plan.subjects.size, "frames" to plan.totalFrames),
            )
            plan
        }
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

        Exact JSON shape:
        {
          "schemaVersion": 1,
          "title": "short project title",
          "unsupportedSubjects": [],
          "scenes": [{
            "title": "short scene title",
            "description": "brief visual scene summary",
            "durationSeconds": 2.0,
            "background": {"skyColor": "SKY_BG", "groundColor": "STONE", "groundY": 0.78},
            "subjects": [{
              "id": "stable_subject_id",
              "name": "subject name",
              "description": "concise visible identity and appearance",
              "shape": "CIRCLE",
              "color": "RED",
              "x": 0.5,
              "y": 0.5,
              "width": 0.18,
              "height": 0.18,
              "motionName": "short action name",
              "motionIntent": "what changes over time",
              "keyframes": [
                {"progress": 0.0, "x": 0.5, "y": 0.2, "rotationDegrees": 0, "scaleX": 1, "scaleY": 1},
                {"progress": 1.0, "x": 0.5, "y": 0.8, "rotationDegrees": 0, "scaleX": 1, "scaleY": 1}
              ]
            }]
          }]
        }

        Construction limits are strict:
        - Only use CIRCLE for genuinely round simple subjects, RECTANGLE for simple box-like subjects,
          and TRIANGLE for simple triangular subjects. Do not approximate people, animals, vehicles,
          detailed props, trees, buildings, furniture or complex silhouettes with primitive placeholders.
        - If any important visible subject or environment element cannot be faithfully built from those
          three shapes, list its name in unsupportedSubjects and do not invent substitute artwork.
        - The only supported scene background is a simple sky plus optional flat ground.
          If the script requires a detailed location/background, list that missing environment in unsupportedSubjects.
        - Use ColorRole values: OUTLINE, SKY_BG, GROUND_PROP, CHARACTER, ACCENT, RED, SKIN, HAIR,
          FABRIC, SHADOW, HIGHLIGHT, WOOD, METAL, WATER, FOLIAGE, STONE.
          Prefer RED for red, WATER for blue, FOLIAGE for green, STONE for grey, WOOD for brown,
          ACCENT for yellow/orange, and HIGHLIGHT for white.
        - Match each subject's color field to its described appearance. A subject described as blue must use WATER,
          red must use RED, green must use FOLIAGE, grey/gray must use STONE, brown must use WOOD.
        - For a left-to-right slide, the first keyframe x MUST be smaller than the final keyframe x.
          For a right-to-left slide, the first keyframe x MUST be larger. Never use identical x values for a slide.
          If the subject stops at the end, include a late keyframe holding the final position.
        - RECTANGLE must have a clearly rectangular silhouette; use visibly different width and height unless
          the script explicitly describes a square box.
        - Subject x/y and keyframe x/y are normalized stage-center positions from 0.05 to 0.95.
          Width/height are normalized stage fractions from 0.02 to 0.85.
        - durationSeconds is 0.5..30.0. Use one to 32 scenes and one to 32 subjects per scene.
        - Each subject may have one motion sequence with 2..24 keyframes. Keyframe progress must start
          at 0, end at 1, and strictly increase. Include intermediate beats such as anticipation,
          contact, squash/stretch, rebound, follow-through and settling when relevant.
        - keyframe scaleX/scaleY are multipliers; rotationDegrees is degrees. Omit keyframes for a static subject.
        - Keep the same subject ID, name, description, shape, color, width and height across recurring appearances.
          Only its position and keyframes may change between scenes.
        - IDs must be simple letters, numbers, underscores, dots or hyphens; no generated ID may start with scene_bg_.
        - Camera is fixed in this version. If the script requires camera movement, list "camera movement"
          in unsupportedSubjects.
        - Do not omit subjects. If unsupportedSubjects is non-empty, the app will explain the gap and stop.
        - Return valid JSON only, with no trailing commas.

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

    private fun extractJsonObject(raw: String): String {
        val text = raw.trim()
        val start = text.indexOf('{')
        require(start >= 0) { "The local model did not return a JSON scene card or production plan." }
        var depth = 0
        var inString = false
        var escaped = false
        for (index in start until text.length) {
            val char = text[index]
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
                        if (depth == 0) return text.substring(start, index + 1)
                    }
                }
            }
        }
        throw IllegalArgumentException("The local model returned incomplete JSON. Try again with a shorter script.")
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

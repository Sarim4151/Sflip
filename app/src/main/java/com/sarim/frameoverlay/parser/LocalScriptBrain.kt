package com.sarim.frameoverlay.parser

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationStage
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
            validateModelFile(modelFile)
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
            // Initialize off the UI thread. A failed initialization must not be closed.
            candidate.initialize()
            try {
                val nextConversation = candidate.createConversation(
                    ConversationConfig(systemInstruction = Contents.of(SYSTEM_INSTRUCTION)),
                )
                engine = candidate
                conversation = nextConversation
                loadedPath = path
            } catch (error: Throwable) {
                candidate.close()
                throw error
            }
            "On-device script brain loaded."
        }
    }

    suspend fun interpret(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): AnimationProductionPlan = withContext(dispatcher) {
        mutex.withLock {
            require(script.isNotBlank()) { "Write an animation script first." }
            require(script.length <= MAX_SCRIPT_CHARS) {
                "This script is too long for one planning pass. Split it into scenes and try again."
            }
            require(fps in 1..60) { "FPS must be between 1 and 60." }
            require(defaultDurationSec in 0.25f..30f) { "Default scene duration is outside the supported range." }
            val activeConversation = conversation
                ?: error("Load a local .litertlm script model before drawing from a script.")
            val response = StringBuilder()
            activeConversation.sendMessageAsync(
                buildPlanningPrompt(script, fps, stage, defaultDurationSec),
            ).collect { chunk ->
                response.append(chunk.toString())
                require(response.length <= MAX_RESPONSE_CHARS) {
                    "The local model produced an oversized plan. Reduce the script length and try again."
                }
            }
            val plan = AnimationProductionPlanJsonParser.parse(extractJsonObject(response.toString()))
            validateModelPlan(plan, fps, stage)
            plan
        }
    }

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

        JSON shape:
        {
          "schemaVersion":1,"id":"local_script_plan","name":"Script Animation","fps":$fps,
          "stage":{"widthPx":${stage.widthPx},"heightPx":${stage.heightPx}},
          "totalFrames":1,"styleProfile":"...",
          "scenes":[{"id":"scene_1","title":"...","startFrame":0,"endFrameExclusive":1,"subjectIds":["subject_1"]}],
          "shots":[{"id":"shot_1","sceneId":"scene_1","startFrame":0,"endFrameExclusive":1,
                    "description":"...","cameraIntent":"..."}],
          "subjects":[{"id":"subject_1","name":"...","kind":"...","species":"...",
                       "visualIdentity":"...","animationMethod":"FRAME_BY_FRAME",
                       "continuityLocks":["..."],"drawingOrder":0,"layerRole":"SUBJECT",
                       "drawingBlueprint":{"anchorX":0.5,"anchorY":0.7,"scaleX":0.3,"scaleY":0.5,
                         "joints":[{"id":"root","parentId":null,"bindX":0.5,"bindY":0.5}],
                         "parts":[{"id":"body","jointId":"root","points":[{"x":0.3,"y":0.3},{"x":0.7,"y":0.3},{"x":0.75,"y":0.7},{"x":0.25,"y":0.7}],"closed":true,"strokeRole":"OUTLINE","fillRole":"FABRIC","fillSeed":{"x":0.5,"y":0.5},"depthOrder":0}]}}],
          "assets":[],"layers":[],"cels":[],
          "actions":[{"id":"action_1","sceneId":"scene_1","shotId":"shot_1",
                      "subjectId":"subject_1","startFrame":0,"endFrameExclusive":1,
                      "actionName":"...","motionIntent":"...","method":"FRAME_BY_FRAME",
                      "keyPoses":[{"frameIndex":0,"description":"...","expression":"...",
                                   "jointTransforms":{}}]}],
          "audioClips":[]
        }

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
        require(start >= 0) { "The local model did not return a JSON production plan." }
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
    private const val MAX_TOTAL_FRAMES = 10_000

    private const val SYSTEM_INSTRUCTION = """
        You are Sflip's private on-device animation script interpreter.
        You produce accurate structured animation plans, not images.
        Never request, create, describe prompts for, or call image-generation services.
        Never invent external artwork files, asset URLs, audio, narration or voice-over.
        Preserve story chronology, subject identity, actions, timing and continuity.
        Return only valid JSON when asked for a production plan.
    """
}

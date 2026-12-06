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
    private var loadedPath: String? = null

    suspend fun loadModel(context: Context, modelFile: File): String = withContext(dispatcher) {
        mutex.withLock {
            require(modelFile.isFile && modelFile.extension.equals("litertlm", true)) {
                "Choose a valid .litertlm model file."
            }
            require(modelFile.length() >= MIN_MODEL_BYTES) {
                "The selected model file is unexpectedly small or incomplete."
            }
            val path = modelFile.canonicalPath
            if (loadedPath == path && engine != null) {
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
                // Probe conversation creation now, but never retain chat history between scripts.
                candidate.createConversation(
                    ConversationConfig(systemInstruction = Contents.of(SYSTEM_INSTRUCTION)),
                ).close()
                engine = candidate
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
            val activeEngine = engine
                ?: error("Load a local .litertlm script model before drawing from a script.")
            val activeConversation = activeEngine.createConversation(
                ConversationConfig(systemInstruction = Contents.of(SYSTEM_INSTRUCTION)),
            )
            try {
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
            } finally {
                activeConversation.close()
            }
        }
    }

    suspend fun release() = withContext(dispatcher) {
        mutex.withLock { releaseLocked() }
    }

    private fun releaseLocked() {
        engine?.close()
        engine = null
        loadedPath = null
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
        require(plan.subjects.all { it.sceneIds.isNotEmpty() }) {
            "Every visible subject must declare the scenes where it appears."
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
          objects and abstract entities. Give each a stable ID and preserve identity.
        - For every subject, include sceneIds listing every scene in which it is visible, including
          static props and background-adjacent subjects that have no action track.
        - Describe each subject's visible appearance, species/kind, proportions, clothing/surface,
          colors, silhouette, distinguishing marks and continuity locks.
        - Resolve pronouns and references using context (he, she, it, they, the same character,
          the previously mentioned object); track who performs each action and on what.
        - Convert every visible event into timed actions with subject, direction, staging,
          interactions/contact and outcome. Do not omit intermediate story beats.
        - Include multiple meaningful key poses with frame indices, visual descriptions and
          expressions; capture anticipation, contact, follow-through and recovery where relevant.
        - Capture prop interactions, environment changes, entrances/exits, occlusion and camera intent.
        - Preserve explicit timing. Use the requested FPS and stage exactly.
        - Every subject and action must use FRAME_BY_FRAME.
        - Do not create dialogue audio, narration, voice-over, music or sound effects.

        JSON shape:
        {
          "schemaVersion":1,"id":"local_script_plan","name":"Script Animation","fps":$fps,
          "stage":{"widthPx":${stage.widthPx},"heightPx":${stage.heightPx}},
          "totalFrames":1,"styleProfile":"...",
          "scenes":[{"id":"scene_1","title":"...","startFrame":0,"endFrameExclusive":1}],
          "shots":[{"id":"shot_1","sceneId":"scene_1","startFrame":0,"endFrameExclusive":1,
                    "description":"...","cameraIntent":"..."}],
          "subjects":[{"id":"subject_1","name":"...","kind":"...","species":"...",
                       "visualIdentity":"...","animationMethod":"FRAME_BY_FRAME",
                       "continuityLocks":["..."],"sceneIds":["scene_1"]}],
          "assets":[],"layers":[],"cels":[],
          "actions":[{"id":"action_1","sceneId":"scene_1","shotId":"shot_1",
                      "subjectId":"subject_1","startFrame":0,"endFrameExclusive":1,
                      "actionName":"...","motionIntent":"...","method":"FRAME_BY_FRAME",
                      "keyPoses":[{"frameIndex":0,"description":"...","expression":"...",
                                   "jointTransforms":{}}]}],
          "audioClips":[]
        }

        Ranges are half-open: startFrame included, endFrameExclusive excluded.
        IDs must be unique. All scene/shot/subject references must exist. Scene frame ranges must
        be contiguous from frame 0 through totalFrames, with no gaps or overlaps.
        Do not create cels, assets, layers, image files or raster images. This is semantic intent;
        Sflip's local drawing engine creates production artwork from the plan.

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

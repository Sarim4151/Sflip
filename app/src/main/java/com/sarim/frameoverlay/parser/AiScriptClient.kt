package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.generation.AiSecretScrubber
import com.sarim.frameoverlay.model.AiModelProvider
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.AnimationStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object AiScriptClient {

    suspend fun generateWithModel(
        provider: AiModelProvider,
        apiKeyOrUrl: String,
        modelName: String,
        script: String,
        framesPerScene: Int,
        fps: Int = 24
    ): Result<AnimationProject> = withContext(Dispatchers.IO) {
        runCatching {
            val prompt = buildAnimePrompt(script, framesPerScene, fps)
            val generatedText = callProvider(provider, apiKeyOrUrl, modelName, prompt)
            val cleaned = stripMarkdownFences(generatedText)
            FrameLoader.parseJson(cleaned).also { project ->
                AnimationProjectQualityGate.requireValid(project)
            }
        }
    }

    suspend fun generateProductionPlanWithModel(
        provider: AiModelProvider,
        apiKeyOrUrl: String,
        modelName: String,
        script: String,
        framesPerScene: Int,
        fps: Int = 24,
        stage: AnimationStage = AnimationStage(1920, 1080)
    ): Result<AnimationProductionPlan> = withContext(Dispatchers.IO) {
        runCatching {
            val prompt = buildProductionPlanPrompt(script, framesPerScene, fps, stage)
            val generatedText = callProvider(provider, apiKeyOrUrl, modelName, prompt)
            val cleaned = stripMarkdownFences(generatedText)
            AnimationProductionPlanJsonParser.parse(cleaned)
        }
    }

    internal fun buildProductionPlanPrompt(
        script: String,
        framesPerScene: Int,
        fps: Int = 24,
        stage: AnimationStage = AnimationStage(1920, 1080)
    ): String = buildString {
        val resolvedFps = fps.coerceIn(1, 30)
        val resolvedFrames = framesPerScene.coerceAtLeast(1)
        appendLine("Act as a 2D anime animation director creating an editor-independent Sflip AnimationProductionPlan.")
        appendLine(CharacterBible.buildConsistencyPromptSummary())
        appendLine("Return ONLY valid JSON with no markdown fences, matching schemaVersion ${AnimationProductionPlanValidator.CURRENT_SCHEMA_VERSION}:")
        appendLine(
            "{\"schemaVersion\":${AnimationProductionPlanValidator.CURRENT_SCHEMA_VERSION}," +
                "\"id\":\"plan-1\",\"name\":\"Anime Scene\",\"fps\":$resolvedFps," +
                "\"stage\":{\"widthPx\":${stage.widthPx},\"heightPx\":${stage.heightPx}},\"totalFrames\":$resolvedFrames," +
                "\"styleProfile\":\"hand-drawn 2D anime, clean organic linework, cel shading\"," +
                "\"scenes\":[{\"id\":\"scene-1\",\"title\":\"Scene 1\",\"startFrame\":0,\"endFrameExclusive\":$resolvedFrames}]," +
                "\"shots\":[{\"id\":\"shot-1\",\"sceneId\":\"scene-1\",\"startFrame\":0,\"endFrameExclusive\":$resolvedFrames,\"description\":\"Clear shot composition\",\"cameraIntent\":\"static\"}]," +
                "\"subjects\":[{\"id\":\"subject-1\",\"name\":\"Character\",\"kind\":\"character\",\"species\":\"human\",\"visualIdentity\":\"Consistent face, hair silhouette, outfit and palette\",\"animationMethod\":\"FRAME_BY_FRAME\",\"continuityLocks\":[\"hair\",\"outfit\",\"palette\"]}]," +
                "\"assets\":[],\"layers\":[{\"id\":\"layer-bg\",\"name\":\"Background\",\"order\":0,\"role\":\"background\"},{\"id\":\"layer-char\",\"name\":\"Character\",\"order\":1,\"role\":\"character\",\"subjectId\":\"subject-1\"}]," +
                "\"cels\":[{\"id\":\"cel-1\",\"layerId\":\"layer-char\",\"startFrame\":0,\"endFrameExclusive\":$resolvedFrames,\"subjectId\":\"subject-1\",\"artworkBrief\":\"Detailed organic anime pose brief\"}]," +
                "\"actions\":[{\"id\":\"action-1\",\"sceneId\":\"scene-1\",\"shotId\":\"shot-1\",\"subjectId\":\"subject-1\",\"startFrame\":0,\"endFrameExclusive\":$resolvedFrames,\"actionName\":\"pose\",\"motionIntent\":\"Readable anticipation, action, follow-through and settle\",\"method\":\"FRAME_BY_FRAME\",\"keyPoses\":[{\"frameIndex\":0,\"description\":\"Opening key pose\"}]}]," +
                "\"audioClips\":[]}"
        )
        appendLine(MotionSkillGuidance.build(script))
        appendLine("PRODUCTION PLAN RULES:")
        appendLine("- Preserve the exact requested fps ($resolvedFps) and stage (${stage.widthPx}x${stage.heightPx}). Use about $resolvedFrames frames per scene unless the script specifies otherwise.")
        appendLine("- All frame ranges are half-open [startFrame, endFrameExclusive) within 0 until totalFrames. Cels on the same layer must never overlap; represent held drawings with endFrameExclusive - startFrame > 1.")
        appendLine("- All entity IDs must be unique and use only letters, digits, '.', '_' or '-' starting with a letter or digit.")
        appendLine("- Support any species or subject kind (human, animal, creature, robot, prop, environment); do not force human-only presets.")
        appendLine("- Use FRAME_BY_FRAME method unless a real rig definition asset is present. Do not invent fake asset file paths, URLs, or audio clips; leave assets and audioClips empty and put detailed organic artwork instructions in each cel's artworkBrief.")
        appendLine("- Do not include narration, speech synthesis, or TTS tracks. Focus strictly on 2D character, object and environment animation—no motion-graphics templates or geometric placeholders.")
        appendLine("Script:")
        appendLine(script)
    }

    internal fun buildAnimePrompt(script: String, framesPerScene: Int, fps: Int = 24): String = buildString {
        val resolvedFps = fps.coerceIn(1, 60)
        appendLine("Act as a skilled 2D anime animation director and clean vector-line artist. Convert the script into editable native KinetiFrame strokes and fills, not stick figures or generic geometric placeholders.")
        appendLine(CharacterBible.buildConsistencyPromptSummary())
        appendLine("Return ONLY valid JSON with no markdown fences, matching this schema:")
        appendLine("{\"name\":\"Anime Animation\",\"fps\":$resolvedFps,\"frames\":[{\"sceneIndex\":0,\"sceneTitle\":\"Scene 1\",\"backgroundStrokes\":[{\"layerIndex\":1,\"durationMs\":200,\"colorRole\":\"OUTLINE\",\"points\":[{\"x\":0.05,\"y\":0.05},{\"x\":0.95,\"y\":0.05},{\"x\":0.95,\"y\":0.75},{\"x\":0.05,\"y\":0.75},{\"x\":0.05,\"y\":0.05}]}],\"backgroundFills\":[{\"layerIndex\":1,\"x\":0.5,\"y\":0.2,\"colorRole\":\"SKY_BG\"}],\"foregroundStrokes\":[{\"layerIndex\":3,\"durationMs\":200,\"colorRole\":\"OUTLINE\",\"points\":[{\"x\":0.4,\"y\":0.5},{\"x\":0.5,\"y\":0.5},{\"x\":0.5,\"y\":0.6},{\"x\":0.4,\"y\":0.6},{\"x\":0.4,\"y\":0.5}]}],\"foregroundFills\":[{\"layerIndex\":3,\"x\":0.45,\"y\":0.55,\"colorRole\":\"CHARACTER\"}]}]}")
        appendLine(MotionSkillGuidance.build(script))
        appendLine("ANIMATION QUALITY RULES:")
        appendLine("- Generate about $framesPerScene frames per scene unless the script specifies a frame count; keep timing at $resolvedFps fps.")
        appendLine("- Design every character once as a recognizable model: consistent face shape, eye spacing/shape, hair silhouette and hairline, outfit seams/details, palette, body proportions and signature accessories.")
        appendLine("- Preserve that exact design in every frame and shot. Never redesign, randomly recolor, add/remove accessories, or change proportions between frames.")
        appendLine("- Keep backgrounds, props and object identities fixed in position and shape unless the script explicitly animates them. Do not make clouds, buildings, furniture or scenery drift just because time advances.")
        appendLine("- Animate with clear readable poses and controlled changes: anticipation, main action, follow-through and recovery. Use smooth arcs, weight, balance, foot contact and believable spacing; avoid jitter, teleporting and random limb changes.")
        appendLine("- For speech, use a small set of consistent mouth shapes; blink naturally and independently of body motion. Expressions should change eyes, brows and mouth without changing the character identity.")
        appendLine("- Draw appealing anime features with clean organic contours, varied line lengths, layered hair locks, clear hands/feet, expressive eyes and deliberate clothing folds. Avoid boxy torsos, stick limbs, repeated circles, crude polygons and symbol-like faces.")
        appendLine("- Use closed contours only where needed for fills; use separate clean open strokes for eyes, brows, hair strands, folds and details. Do not replace a detailed subject with one outline polygon.")
        appendLine("- Keep stroke ordering and the number/roles of stable structural strokes consistent across adjacent frames; change only points belonging to the intended moving parts.")
        appendLine("- Compose each shot intentionally with foreground/midground/background separation, readable silhouettes, safe margins and clear subject focus. Use close-ups for emotion and full-body framing for actions.")
        appendLine("- Use explicit 1-based layerIndex on every stroke and fill: 1=Background, 2=Midground/props, 3=Character, 4=Foreground overlap, 5=Effects. Keep each semantic layer identity stable in every frame.")
        appendLine("- Assign backgrounds, props, character parts, foreground overlaps and effects to separate numbered layers when present. layerIndex must be an integer from 1 to 128; do not put all artwork on layers 1 and 2.")
        appendLine("- The legacy backgroundStrokes/foregroundStrokes arrays classify drawing groups; layerIndex selects the actual KinetiFrame layer. Put fills on the same layer as their enclosing contours.")
        appendLine("- Do not add unrequested characters, props, text, watermarks or scene changes. Every visible element must serve the script.")
        appendLine("- Coordinates must be floats between 0.03 and 0.97; every stroke needs at least two ordered points.")
        appendLine("- Allowed colorRole values: OUTLINE, SKY_BG, GROUND_PROP, CHARACTER, ACCENT. Use consistent roles for the same material across all frames.")
        appendLine("Script:")
        appendLine(script)
    }

    private fun callProvider(
        provider: AiModelProvider,
        apiKeyOrUrl: String,
        modelName: String,
        prompt: String
    ): String {
        val resolvedModel = modelName.trim().ifEmpty { provider.defaultModel }
        return when (provider) {
            AiModelProvider.GEMINI -> callGemini(apiKeyOrUrl.trim(), resolvedModel, prompt)
            AiModelProvider.OPENAI -> callOpenAiCompatible("https://api.openai.com/v1/chat/completions", apiKeyOrUrl.trim(), resolvedModel, prompt)
            AiModelProvider.OPENROUTER -> callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", apiKeyOrUrl.trim(), resolvedModel, prompt)
            AiModelProvider.LOCAL_OLLAMA -> {
                val base = apiKeyOrUrl.trim().trimEnd('/')
                val endpoint = if (base.endsWith("/chat/completions")) base else "$base/v1/chat/completions"
                callOpenAiCompatible(endpoint, "ollama", resolvedModel, prompt)
            }
        }
    }

    private fun stripMarkdownFences(generatedText: String): String =
        generatedText.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()

    internal fun buildGeminiEndpointUrl(model: String): String =
        "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

    private fun callGemini(apiKey: String, model: String, prompt: String): String {
        val endpoint = URL(buildGeminiEndpointUrl(model))
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply { put("parts", JSONArray().put(JSONObject().put("text", prompt))) }))
            put("generationConfig", JSONObject().apply { put("responseMimeType", "application/json") })
        }
        val raw = postJson(endpoint, body, mapOf("x-goog-api-key" to apiKey), listOf(apiKey))
        return JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    }

    private fun callOpenAiCompatible(url: String, apiKey: String, model: String, prompt: String): String {
        val endpoint = URL(url)
        val body = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(JSONObject().apply { put("role", "user"); put("content", prompt) }))
            put("temperature", 0.3)
        }
        val raw = postJson(endpoint, body, mapOf("Authorization" to "Bearer $apiKey"), listOf(apiKey))
        return JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }

    private fun postJson(
        url: URL,
        body: JSONObject,
        headers: Map<String, String>,
        knownSecrets: List<String> = emptyList(),
    ): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            connectTimeout = 20_000; readTimeout = 60_000; doOutput = true
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val rawResponse = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) {
            error(AiSecretScrubber.scrub("Model API error ($code): ${rawResponse.take(180)}", knownSecrets))
        }
        return rawResponse
    }
}

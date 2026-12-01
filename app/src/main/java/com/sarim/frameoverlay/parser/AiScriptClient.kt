package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AiModelProvider
import com.sarim.frameoverlay.model.AnimationProject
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
        framesPerScene: Int
    ): Result<AnimationProject> = withContext(Dispatchers.IO) {
        runCatching {
            val prompt = buildAnimePrompt(script, framesPerScene)
            val resolvedModel = modelName.trim().ifEmpty { provider.defaultModel }

            val generatedText = when (provider) {
                AiModelProvider.GEMINI -> callGemini(apiKeyOrUrl.trim(), resolvedModel, prompt)
                AiModelProvider.OPENAI -> callOpenAiCompatible("https://api.openai.com/v1/chat/completions", apiKeyOrUrl.trim(), resolvedModel, prompt)
                AiModelProvider.OPENROUTER -> callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", apiKeyOrUrl.trim(), resolvedModel, prompt)
                AiModelProvider.LOCAL_OLLAMA -> {
                    val base = apiKeyOrUrl.trim().trimEnd('/')
                    val endpoint = if (base.endsWith("/chat/completions")) base else "$base/v1/chat/completions"
                    callOpenAiCompatible(endpoint, "ollama", resolvedModel, prompt)
                }
            }

            val cleaned = generatedText.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            FrameLoader.parseJson(cleaned)
        }
    }

    private fun buildAnimePrompt(script: String, framesPerScene: Int): String = buildString {
        appendLine("Convert this scene-by-scene animation script into strict JSON for FlipaClip cel-shaded 2D anime or science drawing (NOT stick figures).")
        appendLine(CharacterBible.buildConsistencyPromptSummary())
        appendLine("Return ONLY valid JSON with no markdown fences, matching this schema:")
        appendLine("{\"name\":\"Anime Animation\",\"fps\":24,\"frames\":[{\"sceneIndex\":0,\"sceneTitle\":\"Scene 1\",\"backgroundStrokes\":[{\"durationMs\":200,\"colorRole\":\"OUTLINE\",\"points\":[{\"x\":0.05,\"y\":0.05},{\"x\":0.95,\"y\":0.05},{\"x\":0.95,\"y\":0.75},{\"x\":0.05,\"y\":0.75},{\"x\":0.05,\"y\":0.05}]}],\"backgroundFills\":[{\"x\":0.5,\"y\":0.2,\"colorRole\":\"SKY_BG\"}],\"foregroundStrokes\":[{\"durationMs\":200,\"colorRole\":\"OUTLINE\",\"points\":[{\"x\":0.4,\"y\":0.5},{\"x\":0.5,\"y\":0.5},{\"x\":0.5,\"y\":0.6},{\"x\":0.4,\"y\":0.6},{\"x\":0.4,\"y\":0.5}]}],\"foregroundFills\":[{\"x\":0.45,\"y\":0.55,\"colorRole\":\"CHARACTER\"}]}]}")
        appendLine("Rules:")
        appendLine("- Generate about $framesPerScene frames per scene unless the script specifies a frame count.")
        appendLine("- Maintain strict character consistency: keep head size, hair bangs, and outfit identical across every frame.")
        appendLine("- Use closed volumetric polygons for hair, face, shirt, limbs, vehicles, animals, buildings, and science diagrams.")
        appendLine("- Coordinates must be floats between 0.03 and 0.97.")
        appendLine("- Allowed colorRole values: OUTLINE, SKY_BG, GROUND_PROP, CHARACTER, ACCENT.")
        appendLine("Script:")
        appendLine(script)
    }

    private fun callGemini(apiKey: String, model: String, prompt: String): String {
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply { put("parts", JSONArray().put(JSONObject().put("text", prompt))) }))
            put("generationConfig", JSONObject().apply { put("responseMimeType", "application/json") })
        }
        val raw = postJson(endpoint, body, emptyMap())
        return JSONObject(raw).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
    }

    private fun callOpenAiCompatible(url: String, apiKey: String, model: String, prompt: String): String {
        val endpoint = URL(url)
        val body = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(JSONObject().apply { put("role", "user"); put("content", prompt) }))
            put("temperature", 0.3)
        }
        val raw = postJson(endpoint, body, mapOf("Authorization" to "Bearer $apiKey"))
        return JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
    }

    private fun postJson(url: URL, body: JSONObject, headers: Map<String, String>): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            connectTimeout = 20_000; readTimeout = 60_000; doOutput = true
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val rawResponse = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) error("Model API error ($code): ${rawResponse.take(180)}")
        return rawResponse
    }
}

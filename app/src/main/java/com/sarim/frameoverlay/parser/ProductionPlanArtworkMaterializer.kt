package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import com.sarim.frameoverlay.model.AiModelProvider
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class GeneratedCelImage(
    val bytes: ByteArray,
    val mimeType: String = "image/png",
    val generatorDisclosure: String,
)

fun interface CelImageGenerator {
    suspend fun generate(prompt: String, stage: AnimationStage): GeneratedCelImage
}

data class CelMaterializationResult(
    val updatedPlan: AnimationProductionPlan,
    val materializedCelIds: List<String>,
    val remainingPendingCelIds: List<String>,
    val checkpointFile: File?,
    val failureMessage: String? = null,
) {
    val isComplete: Boolean get() = remainingPendingCelIds.isEmpty() && failureMessage == null
}

class RemoteAiCelImageGenerator(
    private val provider: AiModelProvider,
    private val apiKeyOrUrl: String,
    private val modelName: String,
) : CelImageGenerator {

    override suspend fun generate(prompt: String, stage: AnimationStage): GeneratedCelImage =
        withContext(Dispatchers.IO) {
            val trimmedKey = apiKeyOrUrl.trim()
            require(trimmedKey.isNotEmpty()) { "API key is required to generate cel artwork." }
            when (provider) {
                AiModelProvider.GEMINI -> callGeminiImage(trimmedKey, resolvedImageModel(), prompt)
                AiModelProvider.OPENAI -> callOpenAiImage(trimmedKey, resolvedImageModel(), prompt, stage)
                AiModelProvider.OPENROUTER -> callOpenRouterImage(trimmedKey, resolvedImageModel(), prompt)
                AiModelProvider.LOCAL_OLLAMA -> throw IllegalArgumentException(
                    "Local Ollama chat completions cannot generate raster cel artwork; select an image-capable provider or attach original cel PNG files."
                )
            }
        }

    private fun resolvedImageModel(): String {
        val trimmed = modelName.trim()
        return when (provider) {
            AiModelProvider.GEMINI -> if (trimmed.isEmpty() || !trimmed.contains("image", ignoreCase = true)) {
                "gemini-2.0-flash-preview-image-generation"
            } else {
                trimmed
            }
            AiModelProvider.OPENAI -> if (trimmed.isEmpty() || trimmed.startsWith("gpt-4o")) {
                "gpt-image-1"
            } else {
                trimmed
            }
            AiModelProvider.OPENROUTER -> trimmed.ifEmpty { provider.defaultModel }
            AiModelProvider.LOCAL_OLLAMA -> trimmed
        }
    }

    private fun callGeminiImage(apiKey: String, model: String, prompt: String): GeneratedCelImage {
        val endpoint = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", prompt)))
            }))
            put("generationConfig", JSONObject().apply {
                put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
            })
        }
        val raw = postJson(endpoint, body, emptyMap())
        val parts = JSONObject(raw)
            .getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
        for (i in 0 until parts.length()) {
            val inline = parts.getJSONObject(i).optJSONObject("inlineData") ?: continue
            val mime = inline.optString("mimeType", "image/png").lowercase()
            val b64 = inline.optString("data", "")
            if (b64.isNotBlank()) {
                return GeneratedCelImage(
                    bytes = Base64.decode(b64, Base64.DEFAULT),
                    mimeType = mime,
                    generatorDisclosure = "Generated via Google Gemini ($model)",
                )
            }
        }
        error("Gemini ($model) response did not include an inline image part.")
    }

    private fun callOpenAiImage(apiKey: String, model: String, prompt: String, stage: AnimationStage): GeneratedCelImage {
        val endpoint = URL("https://api.openai.com/v1/images/generations")
        val size = when {
            stage.widthPx > stage.heightPx -> "1536x1024"
            stage.heightPx > stage.widthPx -> "1024x1536"
            else -> "1024x1024"
        }
        val body = JSONObject().apply {
            put("model", model)
            put("prompt", prompt)
            put("n", 1)
            put("size", size)
            put("response_format", "b64_json")
        }
        val raw = postJson(endpoint, body, mapOf("Authorization" to "Bearer $apiKey"))
        val b64 = JSONObject(raw).getJSONArray("data").getJSONObject(0).getString("b64_json")
        return GeneratedCelImage(
            bytes = Base64.decode(b64, Base64.DEFAULT),
            mimeType = "image/png",
            generatorDisclosure = "Generated via OpenAI Images ($model, $size)",
        )
    }

    private fun callOpenRouterImage(apiKey: String, model: String, prompt: String): GeneratedCelImage {
        val endpoint = URL("https://openrouter.ai/api/v1/chat/completions")
        val body = JSONObject().apply {
            put("model", model)
            put("modalities", JSONArray().put("image").put("text"))
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", prompt)
            }))
        }
        val raw = postJson(endpoint, body, mapOf("Authorization" to "Bearer $apiKey"))
        val message = JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        val images = message.optJSONArray("images")
        val dataUri = if (images != null && images.length() > 0) {
            images.getJSONObject(0).optJSONObject("image_url")?.optString("url").orEmpty()
        } else {
            message.optString("content", "")
        }
        val marker = ";base64,"
        val idx = dataUri.indexOf(marker)
        require(idx > 5 && dataUri.startsWith("data:image/")) {
            "OpenRouter ($model) response did not include a base64 image data URI."
        }
        val mime = dataUri.substring(5, idx).lowercase()
        val b64 = dataUri.substring(idx + marker.length).trim()
        return GeneratedCelImage(
            bytes = Base64.decode(b64, Base64.DEFAULT),
            mimeType = mime,
            generatorDisclosure = "Generated via OpenRouter ($model)",
        )
    }

    private fun postJson(url: URL, body: JSONObject, headers: Map<String, String>): String {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val rawResponse = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) error("Image API error ($code): ${rawResponse.take(180)}")
        return rawResponse
    }
}

/**
 * Materializes pending [AnimationCelPlan.artworkBrief] entries into verified raster assets inside
 * app-private `animation-assets/generated/<planId>/`, recording SHA-256 checksums, explicit AI
 * provenance disclosures, and per-cel resumable plan checkpoints. Never generates geometric
 * stand-ins or synthetic placeholder pixels.
 */
object ProductionPlanArtworkMaterializer {
    private val SUPPORTED_MIME_TO_EXT = mapOf(
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "image/webp" to "webp",
    )

    suspend fun materializePendingCels(
        context: Context,
        plan: AnimationProductionPlan,
        generator: CelImageGenerator,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): CelMaterializationResult = withContext(Dispatchers.IO) {
        AnimationProductionPlanValidator.requireValid(plan)
        val pendingCels = plan.cels.filter { it.assetId.isNullOrBlank() }
        if (pendingCels.isEmpty()) {
            return@withContext CelMaterializationResult(
                updatedPlan = plan,
                materializedCelIds = emptyList(),
                remainingPendingCelIds = emptyList(),
                checkpointFile = null,
            )
        }

        val assetsRoot = File(context.applicationContext.filesDir, "animation-assets").canonicalFile
        val planDir = File(assetsRoot, "generated/${plan.id}").canonicalFile
        require(planDir.path.startsWith(assetsRoot.path + File.separator)) {
            "Generated plan directory resolves outside app-private animation-assets."
        }
        require(planDir.mkdirs() || planDir.isDirectory) {
            "Could not create app-private generated artwork directory."
        }
        val checkpointFile = File(planDir, "plan-checkpoint.json")

        var workingPlan = plan
        val materializedIds = mutableListOf<String>()

        for ((index, cel) in pendingCels.withIndex()) {
            val prompt = buildCelArtworkPrompt(workingPlan, cel)
            val generated = runCatching { generator.generate(prompt, workingPlan.stage) }.getOrElse { err ->
                val remaining = workingPlan.cels.filter { it.assetId.isNullOrBlank() }.map { it.id }
                return@withContext CelMaterializationResult(
                    updatedPlan = workingPlan,
                    materializedCelIds = materializedIds,
                    remainingPendingCelIds = remaining,
                    checkpointFile = checkpointFile.takeIf { it.isFile },
                    failureMessage = "Stopped at cel '${cel.id}': ${err.message ?: err::class.java.simpleName}",
                )
            }

            val updateAttempt = runCatching {
                val normalizedMime = generated.mimeType.trim().lowercase()
                val ext = SUPPORTED_MIME_TO_EXT[normalizedMime]
                    ?: throw IllegalArgumentException("Unsupported generated image MIME type: ${generated.mimeType}")
                val assetId = uniqueSafeAssetId(workingPlan, "gen-${cel.id}")
                val fileName = "$assetId.$ext"
                val relativePath = "generated/${workingPlan.id}/$fileName"
                val targetFile = File(assetsRoot, relativePath).canonicalFile
                require(targetFile.path.startsWith(assetsRoot.path + File.separator)) {
                    "Generated cel file resolves outside app-private animation-assets."
                }
                writeVerifiedImageAtomically(targetFile, generated.bytes, normalizedMime)
                val digest = sha256(targetFile)
                val layerRole = workingPlan.layers.firstOrNull { it.id == cel.layerId }?.role ?: "cel"
                val disclosure = generated.generatorDisclosure.trim().ifEmpty { "Generated by configured AI image provider" } +
                    "; visual continuity review required before final export."
                val newAsset = AnimationAssetPlan(
                    id = assetId,
                    role = "generated-$layerRole-cel",
                    mimeType = normalizedMime,
                    origin = AnimationAssetOrigin.AI_GENERATED,
                    relativePath = relativePath,
                    sha256 = digest,
                    aiDisclosure = disclosure,
                    referenceOnly = false,
                    incorporated = false,
                )
                val nextPlan = workingPlan.copy(
                    assets = workingPlan.assets + newAsset,
                    cels = workingPlan.cels.map { existing ->
                        if (existing.id == cel.id) existing.copy(assetId = assetId) else existing
                    },
                )
                AnimationProductionPlanValidator.requireValid(nextPlan)
                writeTextAtomically(checkpointFile, AnimationProductionPlanJsonParser.toJson(nextPlan).toString(2))
                nextPlan
            }

            val nextPlan = updateAttempt.getOrElse { err ->
                val remaining = workingPlan.cels.filter { it.assetId.isNullOrBlank() }.map { it.id }
                return@withContext CelMaterializationResult(
                    updatedPlan = workingPlan,
                    materializedCelIds = materializedIds,
                    remainingPendingCelIds = remaining,
                    checkpointFile = checkpointFile.takeIf { it.isFile },
                    failureMessage = "Rejected generated image for cel '${cel.id}': ${err.message}",
                )
            }

            workingPlan = nextPlan
            materializedIds += cel.id
            onProgress(index + 1, pendingCels.size)
        }

        CelMaterializationResult(
            updatedPlan = workingPlan,
            materializedCelIds = materializedIds,
            remainingPendingCelIds = emptyList(),
            checkpointFile = checkpointFile.takeIf { it.isFile },
        )
    }

    fun bindUserImageToCel(
        context: Context,
        plan: AnimationProductionPlan,
        celId: String,
        sourceFile: File,
        mimeType: String = "image/png",
        author: String = "User-provided",
        license: String = "User-owned",
    ): AnimationProductionPlan {
        AnimationProductionPlanValidator.requireValid(plan)
        val cel = plan.cels.firstOrNull { it.id == celId }
            ?: throw IllegalArgumentException("Unknown cel ID: $celId")
        val normalizedMime = mimeType.trim().lowercase()
        val ext = SUPPORTED_MIME_TO_EXT[normalizedMime]
            ?: throw IllegalArgumentException("Unsupported image MIME type: $mimeType")
        require(sourceFile.isFile && sourceFile.length() > 0L) { "Source image file does not exist or is empty." }

        val assetsRoot = File(context.applicationContext.filesDir, "animation-assets").canonicalFile
        val assetId = uniqueSafeAssetId(plan, "imported-$celId")
        val relativePath = "imported/${plan.id}/$assetId.$ext"
        val destination = File(assetsRoot, relativePath).canonicalFile
        require(destination.path.startsWith(assetsRoot.path + File.separator)) {
            "Imported cel destination resolves outside app-private animation-assets."
        }
        writeVerifiedImageAtomically(destination, sourceFile.readBytes(), normalizedMime)
        val layerRole = plan.layers.firstOrNull { it.id == cel.layerId }?.role ?: "cel"
        val asset = AnimationAssetPlan(
            id = assetId,
            role = "imported-$layerRole-cel",
            mimeType = normalizedMime,
            origin = AnimationAssetOrigin.IMPORTED,
            relativePath = relativePath,
            author = author.trim().ifEmpty { "User-provided" },
            license = license.trim().ifEmpty { "Unverified" },
            sha256 = sha256(destination),
            referenceOnly = false,
            incorporated = false,
        )
        val updated = plan.copy(
            assets = plan.assets + asset,
            cels = plan.cels.map { if (it.id == celId) it.copy(assetId = assetId) else it },
        )
        AnimationProductionPlanValidator.requireValid(updated)
        return updated
    }

    internal fun buildCelArtworkPrompt(plan: AnimationProductionPlan, cel: AnimationCelPlan): String = buildString {
        val layer = plan.layers.firstOrNull { it.id == cel.layerId }
        val subject = cel.subjectId?.let { id -> plan.subjects.firstOrNull { it.id == id } }
        val scene = plan.scenes.firstOrNull { cel.startFrame in it.startFrame until it.endFrameExclusive }
        val shot = plan.shots.firstOrNull { cel.startFrame in it.startFrame until it.endFrameExclusive }
        val action = plan.actions.firstOrNull {
            it.subjectId == cel.subjectId && cel.startFrame < it.endFrameExclusive && cel.endFrameExclusive > it.startFrame
        }
        val isBackgroundLayer = layer?.role?.lowercase() in setOf("background", "environment", "sky", "scenery")

        appendLine("Create a single 2D hand-drawn anime animation cel (${plan.stage.widthPx}x${plan.stage.heightPx}).")
        appendLine("Style profile: ${plan.styleProfile ?: "appealing 2D anime, clean organic linework, cel shading, expressive forms"}.")
        if (scene != null) appendLine("Scene: ${scene.title} (frames ${cel.startFrame}..${cel.endFrameExclusive - 1}).")
        if (shot != null) {
            appendLine("Shot framing: ${shot.description}" + (shot.cameraIntent?.let { " (camera: $it)" } ?: "") + ".")
        }
        if (layer != null) {
            appendLine("Layer: ${layer.name} (role: ${layer.role}).")
        }
        if (isBackgroundLayer) {
            appendLine("Composition: full-bleed painted 2D environment background with clean perspective and depth; do not draw foreground characters onto this background layer.")
        } else {
            appendLine("Composition: isolated ${layer?.role ?: "character/object"} animation cel on a clean transparent background so lower layers remain visible.")
        }
        if (subject != null) {
            appendLine("Subject: ${subject.name} (${subject.kind}${subject.species?.let { ", species: $it" } ?: ""}).")
            appendLine("Visual identity lock: ${subject.visualIdentity}")
            if (subject.continuityLocks.isNotEmpty()) {
                appendLine("Mandatory continuity locks: ${subject.continuityLocks.joinToString(", ")}.")
            }
        }
        if (action != null) {
            appendLine("Action: ${action.actionName} — ${action.motionIntent}")
            val nearestPose = action.keyPoses.minByOrNull { kotlin.math.abs(it.frameIndex - cel.startFrame) }
            if (nearestPose != null) {
                appendLine("Key pose reference (frame ${nearestPose.frameIndex}): ${nearestPose.description}" +
                    (nearestPose.expression?.let { " [expression: $it]" } ?: "") + ".")
            }
        }
        if (!cel.artworkBrief.isNullOrBlank()) {
            appendLine("Cel artwork brief: ${cel.artworkBrief}")
        }
        appendLine("Strict rules: clean organic 2D anime artwork only; no text, subtitles, UI chrome, split panels, watermarks, or crude geometric/stick-figure placeholders.")
    }

    private fun uniqueSafeAssetId(plan: AnimationProductionPlan, candidateBase: String): String {
        val sanitized = candidateBase
            .replace(Regex("[^A-Za-z0-9._-]"), "-")
            .trim('-', '.', '_')
            .ifEmpty { "cel-asset" }
            .let { if (it.first().isLetterOrDigit()) it else "a$it" }
            .take(96)
        val existing = plan.assets.map { it.id }.toSet()
        if (sanitized !in existing) return sanitized
        var suffix = 2
        while ("$sanitized-$suffix" in existing) suffix++
        return "$sanitized-$suffix"
    }

    private fun writeVerifiedImageAtomically(destination: File, bytes: ByteArray, expectedMimeType: String) {
        require(bytes.isNotEmpty()) { "Image payload is empty." }
        require(hasValidRasterHeader(bytes, expectedMimeType)) {
            "Payload is not a valid decodable raster image."
        }
        destination.parentFile?.let { require(it.mkdirs() || it.isDirectory) }
        val temp = File(destination.parentFile, destination.name + ".tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) {
                "Payload is not a valid decodable raster image."
            }
            if (!temp.renameTo(destination)) {
                temp.copyTo(destination, overwrite = true)
                temp.delete()
            }
        } catch (err: Throwable) {
            temp.delete()
            throw err
        }
    }

    private fun hasValidRasterHeader(bytes: ByteArray, mimeType: String): Boolean = when (mimeType) {
        "image/png" -> {
            val pngSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            if (bytes.size < 24 || !bytes.sliceArray(0 until 8).contentEquals(pngSig)) {
                false
            } else {
                val ihdr = bytes[12] == 'I'.code.toByte() &&
                    bytes[13] == 'H'.code.toByte() &&
                    bytes[14] == 'D'.code.toByte() &&
                    bytes[15] == 'R'.code.toByte()
                val width = readBigEndianInt(bytes, 16)
                val height = readBigEndianInt(bytes, 20)
                ihdr && width > 0 && height > 0
            }
        }
        "image/jpeg" -> bytes.size >= 4 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        "image/webp" -> bytes.size >= 16 &&
            bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        else -> false
    }

    private fun readBigEndianInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun writeTextAtomically(destination: File, content: String) {
        destination.parentFile?.let { require(it.mkdirs() || it.isDirectory) }
        val temp = File(destination.parentFile, destination.name + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }
        if (!temp.renameTo(destination)) {
            temp.copyTo(destination, overwrite = true)
            temp.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

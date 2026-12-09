package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/**
 * Injectable HTTP POST transport so cloud providers can be tested deterministically
 * without live network dependencies.
 */
data class HttpPostResponse(
    val statusCode: Int,
    val body: String,
)

fun interface JsonHttpTransport {
    fun postJson(url: String, headers: Map<String, String>, body: String): HttpPostResponse
}

object DefaultJsonHttpTransport : JsonHttpTransport {
    override fun postJson(url: String, headers: Map<String, String>, body: String): HttpPostResponse {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            connectTimeout = 20_000
            readTimeout = 90_000
            doOutput = true
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        return HttpPostResponse(code, text)
    }
}

private fun enforceCloudConsent(
    providerKind: ArtworkGenerationProviderKind,
    consentPolicy: GenerationConsentPolicy,
    request: ArtworkGenerationRequest,
) {
    val consent = consentPolicy.getConsent(providerKind)
    if (!consent.consented) {
        throw ArtworkGenerationException(
            ArtworkGenerationErrorCode.CONSENT_REQUIRED,
            "Explicit user consent is required before sending prompts to ${providerKind.name}.",
        )
    }
    if (request.referenceImages.isNotEmpty() && !consent.allowReferenceImageUpload) {
        throw ArtworkGenerationException(
            ArtworkGenerationErrorCode.REFERENCE_UPLOAD_CONSENT_REQUIRED,
            "Explicit reference-image upload consent is required before sending character/scene references to ${providerKind.name}.",
        )
    }
}

private fun buildCompositePrompt(request: ArtworkGenerationRequest): String = buildString {
    append("Purpose: ${request.purpose.name.lowercase().replace('_', ' ')}. ")
    append("Style: ${request.styleProfile.trim()}. ")
    if (request.transparentBackground) {
        append("Render subject cleanly isolated for transparent-background animation cel use. ")
    }
    append(request.prompt.trim())
    if (!request.negativePrompt.isNullOrBlank()) {
        append(" Avoid: ${request.negativePrompt.trim()}.")
    }
}

/**
 * Gemini native image generation provider.
 * Security: ALWAYS sends the API key via `x-goog-api-key` HTTP header, NEVER in URL query parameters.
 */
class CloudGeminiImageProvider(
    private val apiKeyProvider: () -> String?,
    private val consentPolicy: GenerationConsentPolicy,
    private val transport: JsonHttpTransport = DefaultJsonHttpTransport,
    override val defaultModel: String = "gemini-2.5-flash-image-preview",
) : ArtworkGenerationProvider {

    override val kind: ArtworkGenerationProviderKind = ArtworkGenerationProviderKind.CLOUD_GEMINI
    override val id: String = "cloud-gemini-image"
    override val capabilities = ArtworkGenerationProviderCapabilities(
        supportsReferenceConditioning = true,
        supportsTransparency = false,
        requiresNetwork = true,
        requiresApiKey = true,
        estimatedRamMb = 24,
        mediaTekDimensity7300Compatible = true,
        notes = "Cloud Gemini multimodal image generation with inline reference-image conditioning.",
    )

    override fun isConfigured(): Boolean = !apiKeyProvider()?.trim().isNullOrEmpty()

    override suspend fun generate(request: ArtworkGenerationRequest): Result<ArtworkGenerationResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val started = System.currentTimeMillis()
                enforceCloudConsent(kind, consentPolicy, request)
                val apiKey = apiKeyProvider()?.trim().orEmpty()
                if (apiKey.isEmpty()) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.MISSING_API_KEY,
                        "Gemini API key is not configured.",
                    )
                }
                val model = request.modelOverride?.trim().takeUnless { it.isNullOrEmpty() } ?: defaultModel
                val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"

                val parts = JSONArray()
                request.referenceImages.forEach { ref ->
                    parts.put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", ref.mimeType)
                                .put("data", Base64.encodeToString(ref.bytes, Base64.NO_WRAP)),
                        ),
                    )
                }
                parts.put(JSONObject().put("text", buildCompositePrompt(request)))

                val payload = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", parts)))
                    .put(
                        "generationConfig",
                        JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")),
                    )

                val response = try {
                    transport.postJson(
                        url = endpoint,
                        headers = mapOf("x-goog-api-key" to apiKey),
                        body = payload.toString(),
                    )
                } catch (e: Exception) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.NETWORK_ERROR,
                        AiSecretScrubber.scrub("Gemini network error: ${e.message}", listOf(apiKey)),
                        e,
                    )
                }

                if (response.statusCode !in 200..299) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.HTTP_ERROR,
                        AiSecretScrubber.scrub(
                            "Gemini HTTP ${response.statusCode}: ${response.body.take(240)}",
                            listOf(apiKey),
                        ),
                    )
                }

                val decoded = extractGeminiInlineImage(response.body)
                    ?: throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD,
                        "Gemini response did not contain an inline raster image.",
                    )
                val verifiedMime = detectRasterImageMime(decoded)
                    ?: throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD,
                        "Gemini returned bytes that do not match a valid PNG, JPEG, or WebP header.",
                    )

                ArtworkGenerationResult(
                    imageBytes = decoded,
                    mimeType = verifiedMime,
                    widthPx = request.widthPx,
                    heightPx = request.heightPx,
                    providerKind = kind,
                    providerId = id,
                    modelId = model,
                    sha256 = sha256Hex(decoded),
                    aiDisclosure = "AI-generated via Gemini ($model)",
                    elapsedMs = (System.currentTimeMillis() - started).coerceAtLeast(0L),
                )
            }
        }

    private fun extractGeminiInlineImage(rawJson: String): ByteArray? {
        val root = JSONObject(rawJson)
        val candidates = root.optJSONArray("candidates") ?: return null
        for (i in 0 until candidates.length()) {
            val parts = candidates.optJSONObject(i)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?: continue
            for (j in 0 until parts.length()) {
                val part = parts.optJSONObject(j) ?: continue
                val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data") ?: continue
                val data = inline.optString("data", "").trim()
                if (data.isNotEmpty()) {
                    return Base64.decode(data, Base64.DEFAULT)
                }
            }
        }
        return null
    }
}

/**
 * OpenAI Images API provider (`gpt-image-1` default) with Bearer header authentication,
 * explicit consent enforcement, magic-header validation, and error secret scrubbing.
 */
class CloudOpenAiImageProvider(
    private val apiKeyProvider: () -> String?,
    private val consentPolicy: GenerationConsentPolicy,
    private val transport: JsonHttpTransport = DefaultJsonHttpTransport,
    override val defaultModel: String = "gpt-image-1",
    private val endpointUrl: String = "https://api.openai.com/v1/images/generations",
) : ArtworkGenerationProvider {

    override val kind: ArtworkGenerationProviderKind = ArtworkGenerationProviderKind.CLOUD_OPENAI
    override val id: String = "cloud-openai-image"
    override val capabilities = ArtworkGenerationProviderCapabilities(
        supportsReferenceConditioning = false,
        supportsTransparency = true,
        requiresNetwork = true,
        requiresApiKey = true,
        estimatedRamMb = 24,
        mediaTekDimensity7300Compatible = true,
        notes = "Cloud OpenAI Images API with optional transparent background support.",
    )

    override fun isConfigured(): Boolean = !apiKeyProvider()?.trim().isNullOrEmpty()

    override suspend fun generate(request: ArtworkGenerationRequest): Result<ArtworkGenerationResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val started = System.currentTimeMillis()
                enforceCloudConsent(kind, consentPolicy, request)
                val apiKey = apiKeyProvider()?.trim().orEmpty()
                if (apiKey.isEmpty()) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.MISSING_API_KEY,
                        "OpenAI API key is not configured.",
                    )
                }
                val model = request.modelOverride?.trim().takeUnless { it.isNullOrEmpty() } ?: defaultModel
                val sizeStr = when {
                    request.widthPx > request.heightPx -> "1536x1024"
                    request.heightPx > request.widthPx -> "1024x1536"
                    else -> "1024x1024"
                }
                val body = JSONObject()
                    .put("model", model)
                    .put("prompt", buildCompositePrompt(request))
                    .put("size", sizeStr)
                    .put("response_format", "b64_json")
                if (request.transparentBackground) {
                    body.put("background", "transparent")
                }

                val response = try {
                    transport.postJson(
                        url = endpointUrl,
                        headers = mapOf("Authorization" to "Bearer $apiKey"),
                        body = body.toString(),
                    )
                } catch (e: Exception) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.NETWORK_ERROR,
                        AiSecretScrubber.scrub("OpenAI network error: ${e.message}", listOf(apiKey)),
                        e,
                    )
                }

                if (response.statusCode !in 200..299) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.HTTP_ERROR,
                        AiSecretScrubber.scrub(
                            "OpenAI HTTP ${response.statusCode}: ${response.body.take(240)}",
                            listOf(apiKey),
                        ),
                    )
                }

                val b64 = JSONObject(response.body)
                    .optJSONArray("data")
                    ?.optJSONObject(0)
                    ?.optString("b64_json", "")
                    ?.trim()
                    .orEmpty()
                if (b64.isEmpty()) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD,
                        "OpenAI response did not include b64_json image bytes.",
                    )
                }
                val decoded = Base64.decode(b64, Base64.DEFAULT)
                val verifiedMime = detectRasterImageMime(decoded)
                    ?: throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD,
                        "OpenAI returned bytes that do not match a valid PNG, JPEG, or WebP header.",
                    )

                val warnings = if (request.referenceImages.isNotEmpty()) {
                    listOf("OpenAI /v1/images/generations does not accept inline reference images; reference conditioning was omitted.")
                } else {
                    emptyList()
                }
                ArtworkGenerationResult(
                    imageBytes = decoded,
                    mimeType = verifiedMime,
                    widthPx = request.widthPx,
                    heightPx = request.heightPx,
                    providerKind = kind,
                    providerId = id,
                    modelId = model,
                    sha256 = sha256Hex(decoded),
                    aiDisclosure = "AI-generated via OpenAI ($model)",
                    elapsedMs = (System.currentTimeMillis() - started).coerceAtLeast(0L),
                    warnings = warnings,
                )
            }
        }
}

/**
 * OpenRouter multimodal image generation provider (`/api/v1/chat/completions` with `modalities: ["image", "text"]`).
 */
class CloudOpenRouterImageProvider(
    private val apiKeyProvider: () -> String?,
    private val consentPolicy: GenerationConsentPolicy,
    private val transport: JsonHttpTransport = DefaultJsonHttpTransport,
    override val defaultModel: String = "google/gemini-2.5-flash-image-preview",
    private val endpointUrl: String = "https://openrouter.ai/api/v1/chat/completions",
) : ArtworkGenerationProvider {

    override val kind: ArtworkGenerationProviderKind = ArtworkGenerationProviderKind.CLOUD_OPENROUTER
    override val id: String = "cloud-openrouter-image"
    override val capabilities = ArtworkGenerationProviderCapabilities(
        supportsReferenceConditioning = true,
        supportsTransparency = false,
        requiresNetwork = true,
        requiresApiKey = true,
        estimatedRamMb = 24,
        mediaTekDimensity7300Compatible = true,
        notes = "Cloud OpenRouter multimodal image generation supporting reference-image data URLs.",
    )

    override fun isConfigured(): Boolean = !apiKeyProvider()?.trim().isNullOrEmpty()

    override suspend fun generate(request: ArtworkGenerationRequest): Result<ArtworkGenerationResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                val started = System.currentTimeMillis()
                enforceCloudConsent(kind, consentPolicy, request)
                val apiKey = apiKeyProvider()?.trim().orEmpty()
                if (apiKey.isEmpty()) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.MISSING_API_KEY,
                        "OpenRouter API key is not configured.",
                    )
                }
                val model = request.modelOverride?.trim().takeUnless { it.isNullOrEmpty() } ?: defaultModel

                val contentParts = JSONArray()
                request.referenceImages.forEach { ref ->
                    val dataUrl = "data:${ref.mimeType};base64,${Base64.encodeToString(ref.bytes, Base64.NO_WRAP)}"
                    contentParts.put(
                        JSONObject()
                            .put("type", "image_url")
                            .put("image_url", JSONObject().put("url", dataUrl)),
                    )
                }
                contentParts.put(JSONObject().put("type", "text").put("text", buildCompositePrompt(request)))

                val payload = JSONObject()
                    .put("model", model)
                    .put("modalities", JSONArray().put("image").put("text"))
                    .put(
                        "messages",
                        JSONArray().put(
                            JSONObject()
                                .put("role", "user")
                                .put("content", contentParts),
                        ),
                    )

                val response = try {
                    transport.postJson(
                        url = endpointUrl,
                        headers = mapOf("Authorization" to "Bearer $apiKey"),
                        body = payload.toString(),
                    )
                } catch (e: Exception) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.NETWORK_ERROR,
                        AiSecretScrubber.scrub("OpenRouter network error: ${e.message}", listOf(apiKey)),
                        e,
                    )
                }

                if (response.statusCode !in 200..299) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.HTTP_ERROR,
                        AiSecretScrubber.scrub(
                            "OpenRouter HTTP ${response.statusCode}: ${response.body.take(240)}",
                            listOf(apiKey),
                        ),
                    )
                }

                val decoded = extractOpenRouterImage(response.body)
                    ?: throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD,
                        "OpenRouter response did not include an inline data-URL raster image.",
                    )
                val verifiedMime = detectRasterImageMime(decoded)
                    ?: throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD,
                        "OpenRouter returned bytes that do not match a valid PNG, JPEG, or WebP header.",
                    )

                ArtworkGenerationResult(
                    imageBytes = decoded,
                    mimeType = verifiedMime,
                    widthPx = request.widthPx,
                    heightPx = request.heightPx,
                    providerKind = kind,
                    providerId = id,
                    modelId = model,
                    sha256 = sha256Hex(decoded),
                    aiDisclosure = "AI-generated via OpenRouter ($model)",
                    elapsedMs = (System.currentTimeMillis() - started).coerceAtLeast(0L),
                )
            }
        }

    private fun extractOpenRouterImage(rawJson: String): ByteArray? {
        val message = JSONObject(rawJson)
            .optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?: return null
        val images = message.optJSONArray("images")
        if (images != null) {
            for (i in 0 until images.length()) {
                val url = images.optJSONObject(i)
                    ?.optJSONObject("image_url")
                    ?.optString("url", "")
                    .orEmpty()
                decodeDataUrl(url)?.let { return it }
            }
        }
        return null
    }

    private fun decodeDataUrl(url: String): ByteArray? {
        val marker = ";base64,"
        val idx = url.indexOf(marker)
        if (!url.startsWith("data:image/") || idx < 0) return null
        return Base64.decode(url.substring(idx + marker.length), Base64.DEFAULT)
    }
}

/**
 * Local on-device painter (MediaPipe Image Generator + owner-converted Stable Diffusion 1.5).
 * Without a context or an installed model it fails closed with LOCAL_RUNTIME_UNAVAILABLE.
 * CMF Phone 1 (Dimensity 7300, Mali-G615 MC2, 6 GB RAM) speed and memory: UNVERIFIED until the owner runs the self-test.
 */
class LocalOnDeviceGenerationProvider(private val context: Context? = null) : ArtworkGenerationProvider {
    override val kind: ArtworkGenerationProviderKind = ArtworkGenerationProviderKind.LOCAL_ON_DEVICE
    override val id: String = "local-painter-sd15"
    override val defaultModel: String = "stable-diffusion-1.5 (MediaPipe converted)"
    override val capabilities = ArtworkGenerationProviderCapabilities(
        supportsReferenceConditioning = false,
        supportsTransparency = false,
        requiresNetwork = false,
        requiresApiKey = false,
        estimatedRamMb = 2500,
        mediaTekDimensity7300Compatible = false,
        notes = "Paints with the owner's laptop GPU over Wi-Fi when paired, else on the phone GPU (MediaPipe 0.10.26.1, no longer supported by Google). Phone speed is unverified.",
    )

    override fun isConfigured(): Boolean =
        context?.let { LaptopPainter.load(it) != null || LocalPainterModel.isInstalled(it) } == true

    /**
     * Laptop painter first (fast GPU over home Wi-Fi), then the phone's own model. The result says
     * which one painted; a skipped laptop is reported in warnings, never hidden.
     */
    override suspend fun generate(request: ArtworkGenerationRequest): Result<ArtworkGenerationResult> {
        val ctx = context ?: return Result.failure(
            ArtworkGenerationException(ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE, "Local painting model is not installed."),
        )
        return withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            val seed = (request.seed ?: request.prompt.hashCode().toLong()).toInt()
            val style = SflipStyle.load(ctx)
            val prompt = "${request.prompt}, ${style.painterStyle}"
            val negative = listOfNotNull(request.negativePrompt, style.painterNegative).joinToString(", ")
            val warnings = mutableListOf<String>()
            val guide = request.referenceImages.firstOrNull { it.role == GUIDE_ROLE }?.bytes
            LaptopPainter.load(ctx)?.let { laptop ->
                try {
                    val name = LaptopPainter.health(laptop)
                    val png = LaptopPainter.paint(laptop, prompt, negative, seed, request.widthPx, request.heightPx, guidePng = guide, identity = request.subjectId?.takeIf { it.startsWith("look:") })
                    return@withContext Result.success(result(request, png, "laptop: $name", "Painted on the owner's laptop over home Wi-Fi ($name).", started, warnings))
                } catch (e: ArtworkGenerationException) {
                    warnings += "Laptop painter skipped: ${e.message}"
                }
            }
            if (guide != null) {
                return@withContext Result.failure(
                    ArtworkGenerationException(
                        ArtworkGenerationErrorCode.UNSUPPORTED_BY_PROVIDER,
                        (warnings + "Frame-by-frame painting needs the laptop painter; the phone runtime cannot repaint a sketch yet.").joinToString(" "),
                    ),
                )
            }
            LocalPainterModel.inspect(LocalPainterModel.modelDir(ctx)).problem?.let { problem ->
                return@withContext Result.failure(
                    ArtworkGenerationException(ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE, (warnings + problem).joinToString(" ")),
                )
            }
            runCatching {
                val painted = withContext(Dispatchers.Default) { LocalPainterModel.paint(ctx, prompt, seed) }
                val sized = com.sarim.frameoverlay.parser.KinetiFrameProjectImporter.coverCrop(painted, request.widthPx, request.heightPx)
                val png = ByteArrayOutputStream().use { out -> sized.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
                result(request, png, "phone: $defaultModel", "Painted on this phone by a local Stable Diffusion 1.5 model.", started, warnings)
            }
        }
    }

    companion object {
        /** Reference role for a frame's pose sketch that the painter repaints. */
        const val GUIDE_ROLE = "guide"
    }

    private fun result(request: ArtworkGenerationRequest, png: ByteArray, model: String, disclosure: String, started: Long, warnings: List<String>) =
        ArtworkGenerationResult(
            imageBytes = png,
            mimeType = "image/png",
            widthPx = request.widthPx,
            heightPx = request.heightPx,
            providerKind = kind,
            providerId = id,
            modelId = model,
            sha256 = sha256Hex(png),
            aiDisclosure = disclosure,
            elapsedMs = System.currentTimeMillis() - started,
            warnings = warnings.toList(),
        )
}

/**
 * Offline, zero-model procedural raster renderer strictly scoped to atmospheric sky/lighting
 * backdrops (never used to fabricate characters or poses).
 */
class ProceduralAtmosphereProvider : ArtworkGenerationProvider {
    override val kind: ArtworkGenerationProviderKind = ArtworkGenerationProviderKind.PROCEDURAL_RASTER
    override val id: String = "procedural-atmosphere-v1"
    override val defaultModel: String = "procedural-gradient-v1"
    override val capabilities = ArtworkGenerationProviderCapabilities(
        supportsReferenceConditioning = false,
        supportsTransparency = true,
        requiresNetwork = false,
        requiresApiKey = false,
        estimatedRamMb = 8,
        mediaTekDimensity7300Compatible = true,
        notes = "Offline deterministic procedural raster generator for atmospheric/sky/lighting environment layers only.",
    )

    override fun isConfigured(): Boolean = true

    override suspend fun generate(request: ArtworkGenerationRequest): Result<ArtworkGenerationResult> =
        withContext(Dispatchers.Default) {
            runCatching {
                val started = System.currentTimeMillis()
                if (request.purpose != ArtworkGenerationPurpose.ENVIRONMENT_LAYER) {
                    throw ArtworkGenerationException(
                        ArtworkGenerationErrorCode.UNSUPPORTED_BY_PROVIDER,
                        "ProceduralAtmosphereProvider only supports ENVIRONMENT_LAYER, not ${request.purpose}.",
                    )
                }
                val bmp = Bitmap.createBitmap(request.widthPx, request.heightPx, Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(bmp)
                    val lower = request.prompt.lowercase()
                    val (topColor, bottomColor) = when {
                        "night" in lower || "magic" in lower || "glow" in lower ->
                            Color.rgb(18, 28, 62) to Color.rgb(46, 86, 118)
                        "sunset" in lower || "dusk" in lower ->
                            Color.rgb(66, 38, 86) to Color.rgb(232, 134, 88)
                        else ->
                            Color.rgb(98, 166, 232) to Color.rgb(218, 238, 250)
                    }
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f,
                            0f,
                            0f,
                            request.heightPx.toFloat(),
                            topColor,
                            bottomColor,
                            Shader.TileMode.CLAMP,
                        )
                    }
                    canvas.drawRect(0f, 0f, request.widthPx.toFloat(), request.heightPx.toFloat(), paint)
                    val out = ByteArrayOutputStream()
                    check(bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encode failed." }
                    val bytes = out.toByteArray()
                    ArtworkGenerationResult(
                        imageBytes = bytes,
                        mimeType = "image/png",
                        widthPx = request.widthPx,
                        heightPx = request.heightPx,
                        providerKind = kind,
                        providerId = id,
                        modelId = defaultModel,
                        sha256 = sha256Hex(bytes),
                        aiDisclosure = "Procedural offline raster atmosphere (non-AI)",
                        elapsedMs = (System.currentTimeMillis() - started).coerceAtLeast(0L),
                    )
                } finally {
                    bmp.recycle()
                }
            }
        }
}

/**
 * Modular provider router with disk-backed content-addressed caching and provenance metadata.
 * Stores cached assets strictly inside app-private `filesDir/animation-assets/generated-cache/`.
 */
class ArtworkGenerationRouter(
    private val cacheRoot: File,
    providers: List<ArtworkGenerationProvider>,
) {
    constructor(context: Context, providers: List<ArtworkGenerationProvider>) : this(
        File(context.applicationContext.filesDir, "animation-assets/generated-cache"),
        providers,
    )

    private val providersByKind: Map<ArtworkGenerationProviderKind, ArtworkGenerationProvider> =
        providers.associateBy { it.kind }

    fun availableProviders(): List<ArtworkGenerationProvider> = providersByKind.values.toList()

    fun providerFor(kind: ArtworkGenerationProviderKind): ArtworkGenerationProvider? = providersByKind[kind]

    suspend fun generate(
        preferredKind: ArtworkGenerationProviderKind,
        request: ArtworkGenerationRequest,
        allowCache: Boolean = true,
    ): Result<ArtworkGenerationResult> = withContext(Dispatchers.IO) {
        val provider = providersByKind[preferredKind]
            ?: return@withContext Result.failure(
                ArtworkGenerationException(
                    ArtworkGenerationErrorCode.UNSUPPORTED_BY_PROVIDER,
                    "No provider registered for $preferredKind.",
                ),
            )
        val resolvedModel = request.modelOverride?.trim().takeUnless { it.isNullOrEmpty() } ?: provider.defaultModel
        val cacheKey = request.cacheKey(provider.id, resolvedModel)
        if (allowCache) {
            readCached(cacheKey)?.let { return@withContext Result.success(it) }
        }
        val result = provider.generate(request)
        result.onSuccess { generated ->
            if (allowCache) {
                writeCached(cacheKey, generated)
            }
        }
        result
    }

    private fun readCached(cacheKey: String): ArtworkGenerationResult? {
        val metaFile = File(cacheRoot, "$cacheKey.json")
        if (!metaFile.isFile) return null
        return runCatching {
            val meta = JSONObject(metaFile.readText(Charsets.UTF_8))
            val imageFile = File(cacheRoot, meta.getString("imageFileName"))
            if (!imageFile.isFile) return null
            val bytes = imageFile.readBytes()
            val expectedSha = meta.getString("sha256")
            if (sha256Hex(bytes) != expectedSha) return null
            val mime = detectRasterImageMime(bytes) ?: return null
            ArtworkGenerationResult(
                imageBytes = bytes,
                mimeType = mime,
                widthPx = meta.getInt("widthPx"),
                heightPx = meta.getInt("heightPx"),
                providerKind = ArtworkGenerationProviderKind.valueOf(meta.getString("providerKind")),
                providerId = meta.getString("providerId"),
                modelId = meta.getString("modelId"),
                sha256 = expectedSha,
                aiDisclosure = meta.getString("aiDisclosure"),
                elapsedMs = 0L,
                cached = true,
            )
        }.getOrNull()
    }

    private fun writeCached(cacheKey: String, result: ArtworkGenerationResult) {
        cacheRoot.mkdirs()
        val ext = mimeToFileExtension(result.mimeType)
        val imageFileName = "$cacheKey.$ext"
        val imageFile = File(cacheRoot, imageFileName)
        val tempImage = File(cacheRoot, "$imageFileName.tmp.${abs(System.nanoTime())}")
        FileOutputStream(tempImage).use { it.write(result.imageBytes) }
        if (imageFile.exists()) imageFile.delete()
        check(tempImage.renameTo(imageFile)) { "Could not commit cached image file." }

        val meta = JSONObject()
            .put("imageFileName", imageFileName)
            .put("mimeType", result.mimeType)
            .put("widthPx", result.widthPx)
            .put("heightPx", result.heightPx)
            .put("providerKind", result.providerKind.name)
            .put("providerId", result.providerId)
            .put("modelId", result.modelId)
            .put("sha256", result.sha256)
            .put("aiDisclosure", result.aiDisclosure)
        val metaFile = File(cacheRoot, "$cacheKey.json")
        val tempMeta = File(cacheRoot, "$cacheKey.json.tmp.${abs(System.nanoTime())}")
        tempMeta.writeText(meta.toString(2), Charsets.UTF_8)
        if (metaFile.exists()) metaFile.delete()
        check(tempMeta.renameTo(metaFile)) { "Could not commit cached provenance metadata." }
    }
}

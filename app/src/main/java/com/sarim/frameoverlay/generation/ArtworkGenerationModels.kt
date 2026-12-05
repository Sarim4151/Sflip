package com.sarim.frameoverlay.generation

import java.security.MessageDigest

/**
 * Modular artwork generation provider categories.
 * Cloud providers are optional and strictly separated from the offline-capable native editor.
 */
enum class ArtworkGenerationProviderKind {
    CLOUD_GEMINI,
    CLOUD_OPENAI,
    CLOUD_OPENROUTER,
    LOCAL_ON_DEVICE,
    USER_IMPORTED,
    PROCEDURAL_RASTER,
}

/**
 * Structured animation-production purpose for a generated raster asset.
 * Distinguishes character/environment reference sheets from frame-specific animation cels.
 */
enum class ArtworkGenerationPurpose {
    CHARACTER_REFERENCE_SHEET,
    CHARACTER_TURNAROUND,
    CHARACTER_EXPRESSION_SHEET,
    CHARACTER_MOUTH_SHEET,
    CHARACTER_POSE_REFERENCE,
    ENVIRONMENT_LAYER,
    PROP_ASSET,
    ANIMATION_KEY_CEL,
    ANIMATION_BREAKDOWN_CEL,
    ANIMATION_IN_BETWEEN_CEL,
}

/**
 * Reference image passed to reference-conditioned providers to maintain character/style consistency
 * rather than relying on repeated text-only prompting.
 */
data class ArtworkReferenceImage(
    val role: String,
    val mimeType: String,
    val bytes: ByteArray,
    val sha256: String = sha256Hex(bytes),
) {
    init {
        require(role.isNotBlank()) { "Reference image role must not be blank." }
        require(mimeType.isNotBlank()) { "Reference image MIME type must not be blank." }
        require(bytes.isNotEmpty()) { "Reference image bytes must not be empty." }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ArtworkReferenceImage) return false
        return role == other.role && mimeType == other.mimeType && sha256 == other.sha256 && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = role.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + sha256.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/**
 * Input contract for any artwork generation provider.
 */
data class ArtworkGenerationRequest(
    val purpose: ArtworkGenerationPurpose,
    val prompt: String,
    val widthPx: Int,
    val heightPx: Int,
    val styleProfile: String = "hand-drawn 2D anime, clean organic linework, cel shading",
    val negativePrompt: String? = null,
    val transparentBackground: Boolean = false,
    val seed: Long? = null,
    val modelOverride: String? = null,
    val referenceImages: List<ArtworkReferenceImage> = emptyList(),
    val subjectId: String? = null,
    val sceneId: String? = null,
    val celId: String? = null,
) {
    init {
        require(prompt.isNotBlank()) { "Generation prompt must not be blank." }
        require(widthPx in 64..4096) { "widthPx must be in 64..4096 (was $widthPx)." }
        require(heightPx in 64..4096) { "heightPx must be in 64..4096 (was $heightPx)." }
    }

    /** Deterministic content key used for local disk caching and provenance tracking. */
    fun cacheKey(providerId: String, resolvedModel: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val parts = listOf(
            providerId,
            resolvedModel,
            purpose.name,
            prompt.trim(),
            negativePrompt?.trim().orEmpty(),
            styleProfile.trim(),
            "${widthPx}x${heightPx}",
            transparentBackground.toString(),
            seed?.toString().orEmpty(),
            referenceImages.joinToString(",") { "${it.role}:${it.sha256}" },
        )
        parts.forEach { part ->
            digest.update(part.toByteArray(Charsets.UTF_8))
            digest.update(0)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * Verified raster output produced by an [ArtworkGenerationProvider].
 */
data class ArtworkGenerationResult(
    val imageBytes: ByteArray,
    val mimeType: String,
    val widthPx: Int,
    val heightPx: Int,
    val providerKind: ArtworkGenerationProviderKind,
    val providerId: String,
    val modelId: String,
    val sha256: String,
    val aiDisclosure: String,
    val elapsedMs: Long,
    val cached: Boolean = false,
    val warnings: List<String> = emptyList(),
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ArtworkGenerationResult) return false
        return sha256 == other.sha256 &&
            mimeType == other.mimeType &&
            widthPx == other.widthPx &&
            heightPx == other.heightPx &&
            providerKind == other.providerKind &&
            providerId == other.providerId &&
            modelId == other.modelId &&
            aiDisclosure == other.aiDisclosure &&
            cached == other.cached &&
            warnings == other.warnings &&
            imageBytes.contentEquals(other.imageBytes)
    }

    override fun hashCode(): Int {
        var result = sha256.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        result = 31 * result + providerKind.hashCode()
        result = 31 * result + providerId.hashCode()
        result = 31 * result + modelId.hashCode()
        result = 31 * result + aiDisclosure.hashCode()
        return result
    }
}

/**
 * Honest capability and hardware-envelope descriptor for each provider.
 */
data class ArtworkGenerationProviderCapabilities(
    val supportsReferenceConditioning: Boolean,
    val supportsTransparency: Boolean,
    val requiresNetwork: Boolean,
    val requiresApiKey: Boolean,
    val estimatedRamMb: Int,
    val mediaTekDimensity7300Compatible: Boolean,
    val notes: String,
)

enum class ArtworkGenerationErrorCode {
    CONSENT_REQUIRED,
    REFERENCE_UPLOAD_CONSENT_REQUIRED,
    MISSING_API_KEY,
    UNSUPPORTED_BY_PROVIDER,
    LOCAL_RUNTIME_UNAVAILABLE,
    NETWORK_ERROR,
    HTTP_ERROR,
    INVALID_IMAGE_PAYLOAD,
    CANCELLED,
}

class ArtworkGenerationException(
    val code: ArtworkGenerationErrorCode,
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Common interface for local, cloud, procedural, and imported artwork generation backends.
 */
interface ArtworkGenerationProvider {
    val kind: ArtworkGenerationProviderKind
    val id: String
    val defaultModel: String
    val capabilities: ArtworkGenerationProviderCapabilities

    fun isConfigured(): Boolean

    suspend fun generate(request: ArtworkGenerationRequest): Result<ArtworkGenerationResult>
}

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

internal fun detectRasterImageMime(bytes: ByteArray): String? {
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() &&
        bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() &&
        bytes[7] == 0x0A.toByte()
    ) {
        return "image/png"
    }
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()
    ) {
        return "image/jpeg"
    }
    if (bytes.size >= 12 &&
        bytes[0] == 0x52.toByte() &&
        bytes[1] == 0x49.toByte() &&
        bytes[2] == 0x46.toByte() &&
        bytes[3] == 0x46.toByte() &&
        bytes[8] == 0x57.toByte() &&
        bytes[9] == 0x45.toByte() &&
        bytes[10] == 0x42.toByte() &&
        bytes[11] == 0x50.toByte()
    ) {
        return "image/webp"
    }
    return null
}

internal fun mimeToFileExtension(mimeType: String): String = when (mimeType.trim().lowercase()) {
    "image/png" -> "png"
    "image/jpeg", "image/jpg" -> "jpg"
    "image/webp" -> "webp"
    else -> "bin"
}

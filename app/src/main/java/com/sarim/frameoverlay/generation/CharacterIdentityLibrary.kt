package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

enum class CharacterSheetKind(
    val purpose: ArtworkGenerationPurpose,
    val promptDirective: String,
) {
    FRONT_VIEW(
        ArtworkGenerationPurpose.CHARACTER_REFERENCE_SHEET,
        "Full-body front view standing neutral pose, clear silhouette, model-sheet proportions, plain light neutral background.",
    ),
    THREE_QUARTER_VIEW(
        ArtworkGenerationPurpose.CHARACTER_TURNAROUND,
        "Full-body three-quarter view matching the exact same character design, proportions, hair silhouette, outfit seams, and color palette as the reference sheet.",
    ),
    SIDE_VIEW(
        ArtworkGenerationPurpose.CHARACTER_TURNAROUND,
        "Full-body side profile view matching the exact same character design, height, hair volume, clothing layers, and palette as the reference sheet.",
    ),
    BACK_VIEW(
        ArtworkGenerationPurpose.CHARACTER_TURNAROUND,
        "Full-body back view matching the exact same hair silhouette, back of clothing, accessories, and proportions as the reference sheet.",
    ),
    EXPRESSION_SHEET(
        ArtworkGenerationPurpose.CHARACTER_EXPRESSION_SHEET,
        "Close-up facial expression sheet showing distinct readable expressions on the exact same character face, eye shape, hairline, and palette as the reference sheet.",
    ),
    MOUTH_SHAPE_SHEET(
        ArtworkGenerationPurpose.CHARACTER_MOUTH_SHEET,
        "Clean 2D animation mouth-shape reference chart (closed, slightly open, open smile, surprised O, wide shout) matching the exact same character face and linework.",
    ),
    POSE_REFERENCE(
        ArtworkGenerationPurpose.CHARACTER_POSE_REFERENCE,
        "Dynamic action pose sheet illustrating key animation poses with clear line of action, weight, balance, and exact character consistency with the reference sheet.",
    ),
}

data class CharacterDesignSpec(
    val id: String,
    val name: String,
    val species: String = "human",
    val ageRange: String = "young adult",
    val artStyle: String = "hand-drawn 2D anime, clean organic linework, cel shading",
    val bodyProportions: String = "balanced 6.5-head anime proportions",
    val hair: String,
    val facialFeatures: String,
    val clothing: String,
    val personality: String = "curious and expressive",
    val expressions: List<String> = listOf("neutral", "curious", "surprised", "gentle smile"),
    val intendedActions: List<String> = listOf("walking", "kneeling", "examining", "reaching"),
    val signatureAccessories: List<String> = emptyList(),
    val continuityLocks: List<String> = listOf("face-shape", "hair-silhouette", "outfit-details", "color-palette"),
) {
    init {
        require(SAFE_ID_REGEX.matches(id)) { "Character id '$id' must match ${SAFE_ID_REGEX.pattern}." }
        require(name.isNotBlank()) { "Character name must not be blank." }
        require(hair.isNotBlank()) { "Character hair description must not be blank." }
        require(clothing.isNotBlank()) { "Character clothing description must not be blank." }
    }

    fun visualIdentitySummary(): String = buildString {
        append("$name ($ageRange $species): $bodyProportions. ")
        append("Hair: $hair. Face: $facialFeatures. Outfit: $clothing.")
        if (signatureAccessories.isNotEmpty()) {
            append(" Accessories: ${signatureAccessories.joinToString(", ")}.")
        }
        append(" Personality: $personality.")
    }

    companion object {
        private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    }
}

data class CharacterPaletteSwatch(
    val role: String,
    val argbInt: Int,
) {
    val hex: String
        get() = "#%06X".format(argbInt and 0xFFFFFF)
}

data class StoredCharacterAsset(
    val assetId: String,
    val sheetKind: CharacterSheetKind,
    /** App-private path relative to `filesDir/animation-assets/`. */
    val relativePath: String,
    val mimeType: String,
    val widthPx: Int,
    val heightPx: Int,
    val sha256: String,
    val providerKind: ArtworkGenerationProviderKind,
    val providerId: String,
    val modelId: String,
    val aiDisclosure: String,
    val approvedByHuman: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

data class CharacterIdentityRecord(
    val spec: CharacterDesignSpec,
    val paletteSwatches: List<CharacterPaletteSwatch>,
    val assets: Map<CharacterSheetKind, StoredCharacterAsset>,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
) {
    fun toAnimationSubjectPlan(
        animationMethod: AnimationMethod = AnimationMethod.FRAME_BY_FRAME,
        rigDefinitionAssetId: String? = null,
    ): AnimationSubjectPlan = AnimationSubjectPlan(
        id = spec.id,
        name = spec.name,
        kind = "character",
        species = spec.species,
        visualIdentity = buildString {
            append(spec.visualIdentitySummary())
            if (paletteSwatches.isNotEmpty()) {
                append(" Palette: ${paletteSwatches.joinToString(", ") { "${it.role}=${it.hex}" }}.")
            }
        },
        animationMethod = animationMethod,
        rigDefinitionAssetId = rigDefinitionAssetId,
        approvedModelSheetAssetIds = assets.values.map { it.assetId },
        continuityLocks = spec.continuityLocks,
    )

    fun toAnimationAssetPlans(): List<AnimationAssetPlan> = assets.values.map { asset ->
        AnimationAssetPlan(
            id = asset.assetId,
            role = "character-${asset.sheetKind.name.lowercase().replace('_', '-')}",
            mimeType = asset.mimeType,
            origin = if (asset.providerKind == ArtworkGenerationProviderKind.USER_IMPORTED) {
                AnimationAssetOrigin.IMPORTED
            } else {
                AnimationAssetOrigin.AI_GENERATED
            },
            relativePath = asset.relativePath,
            sha256 = asset.sha256,
            aiDisclosure = asset.aiDisclosure,
            referenceOnly = true,
            incorporated = false,
        )
    }
}

/**
 * Extracts deterministic dominant color swatches from a decoded character reference bitmap
 * using 4-bit-per-channel quantization, ignoring fully transparent pixels.
 */
object CharacterPaletteExtractor {
    fun extract(bitmap: Bitmap, maxSwatches: Int = 6): List<CharacterPaletteSwatch> {
        require(!bitmap.isRecycled) { "Bitmap is recycled." }
        val stepX = (bitmap.width / 32).coerceAtLeast(1)
        val stepY = (bitmap.height / 32).coerceAtLeast(1)
        val counts = LinkedHashMap<Int, Int>()
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                if (Color.alpha(px) >= 128) {
                    val r = (Color.red(px) and 0xF0) or 0x08
                    val g = (Color.green(px) and 0xF0) or 0x08
                    val b = (Color.blue(px) and 0xF0) or 0x08
                    val quantized = Color.rgb(r, g, b)
                    counts[quantized] = (counts[quantized] ?: 0) + 1
                }
                x += stepX
            }
            y += stepY
        }
        val roleNames = listOf("primary", "secondary", "accent-1", "accent-2", "shadow", "highlight")
        return counts.entries
            .sortedByDescending { it.value }
            .take(maxSwatches.coerceAtLeast(1))
            .mapIndexed { idx, (colorInt, _) ->
                CharacterPaletteSwatch(
                    role = roleNames.getOrElse(idx) { "swatch-${idx + 1}" },
                    argbInt = colorInt,
                )
            }
    }
}

/**
 * Persistent disk-backed character identity library stored inside app-private
 * `filesDir/animation-assets/characters/<charId>/`.
 */
class CharacterIdentityStore(
    private val assetsRoot: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "animation-assets"))

    private val charactersRoot: File get() = File(assetsRoot, "characters")

    fun writeAssetBytes(
        characterId: String,
        sheetKind: CharacterSheetKind,
        bytes: ByteArray,
        mimeType: String,
    ): String {
        val ext = mimeToFileExtension(mimeType)
        val relativePath = "characters/$characterId/${sheetKind.name.lowercase()}.$ext"
        val dest = resolveSafe(relativePath)
        dest.parentFile?.mkdirs()
        val temp = File(dest.parentFile, "${dest.name}.tmp.${abs(System.nanoTime())}")
        FileOutputStream(temp).use { it.write(bytes) }
        if (dest.exists()) dest.delete()
        check(temp.renameTo(dest)) { "Could not commit character asset $relativePath." }
        return relativePath
    }

    fun save(record: CharacterIdentityRecord) {
        val file = identityFile(record.spec.id)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp.${abs(System.nanoTime())}")
        temp.writeText(serialize(record).toString(2), Charsets.UTF_8)
        if (file.exists()) file.delete()
        check(temp.renameTo(file)) { "Could not commit character identity ${record.spec.id}." }
    }

    fun load(characterId: String): CharacterIdentityRecord? {
        val file = identityFile(characterId)
        if (!file.isFile) return null
        return runCatching { deserialize(JSONObject(file.readText(Charsets.UTF_8))) }.getOrNull()
    }

    fun listAll(): List<CharacterIdentityRecord> {
        if (!charactersRoot.isDirectory) return emptyList()
        return charactersRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { load(it.name) }
            ?.sortedBy { it.spec.name.lowercase() }
            .orEmpty()
    }

    fun delete(characterId: String): Boolean {
        val dir = File(charactersRoot, characterId).canonicalFile
        if (!dir.path.startsWith(charactersRoot.canonicalPath + File.separator)) return false
        return dir.deleteRecursively()
    }

    /**
     * Loads verified reference images (front view first) for reference-conditioned generation.
     * Verifies SHA-256 against stored metadata so corrupted files are never silently used.
     */
    fun loadReferenceImages(
        characterId: String,
        preferredKinds: List<CharacterSheetKind> = listOf(
            CharacterSheetKind.FRONT_VIEW,
            CharacterSheetKind.THREE_QUARTER_VIEW,
            CharacterSheetKind.EXPRESSION_SHEET,
        ),
    ): List<ArtworkReferenceImage> {
        val record = load(characterId) ?: return emptyList()
        return preferredKinds.mapNotNull { kind ->
            val asset = record.assets[kind] ?: return@mapNotNull null
            val file = resolveSafe(asset.relativePath)
            if (!file.isFile) return@mapNotNull null
            val bytes = file.readBytes()
            if (sha256Hex(bytes) != asset.sha256) return@mapNotNull null
            ArtworkReferenceImage(
                role = "character-${kind.name.lowercase()}",
                mimeType = asset.mimeType,
                bytes = bytes,
                sha256 = asset.sha256,
            )
        }
    }

    private fun identityFile(characterId: String): File =
        resolveSafe("characters/$characterId/identity.json")

    private fun resolveSafe(relativePath: String): File {
        val canonicalRoot = assetsRoot.canonicalFile
        val resolved = File(canonicalRoot, relativePath).canonicalFile
        require(resolved.path.startsWith(canonicalRoot.path + File.separator)) {
            "Character path escapes app-private animation-assets: $relativePath"
        }
        return resolved
    }

    private fun serialize(record: CharacterIdentityRecord): JSONObject {
        val spec = record.spec
        val specJson = JSONObject()
            .put("id", spec.id)
            .put("name", spec.name)
            .put("species", spec.species)
            .put("ageRange", spec.ageRange)
            .put("artStyle", spec.artStyle)
            .put("bodyProportions", spec.bodyProportions)
            .put("hair", spec.hair)
            .put("facialFeatures", spec.facialFeatures)
            .put("clothing", spec.clothing)
            .put("personality", spec.personality)
            .put("expressions", JSONArray(spec.expressions))
            .put("intendedActions", JSONArray(spec.intendedActions))
            .put("signatureAccessories", JSONArray(spec.signatureAccessories))
            .put("continuityLocks", JSONArray(spec.continuityLocks))

        val swatchesJson = JSONArray()
        record.paletteSwatches.forEach { s ->
            swatchesJson.put(JSONObject().put("role", s.role).put("argbInt", s.argbInt).put("hex", s.hex))
        }

        val assetsJson = JSONArray()
        record.assets.values.forEach { a ->
            assetsJson.put(
                JSONObject()
                    .put("assetId", a.assetId)
                    .put("sheetKind", a.sheetKind.name)
                    .put("relativePath", a.relativePath)
                    .put("mimeType", a.mimeType)
                    .put("widthPx", a.widthPx)
                    .put("heightPx", a.heightPx)
                    .put("sha256", a.sha256)
                    .put("providerKind", a.providerKind.name)
                    .put("providerId", a.providerId)
                    .put("modelId", a.modelId)
                    .put("aiDisclosure", a.aiDisclosure)
                    .put("approvedByHuman", a.approvedByHuman)
                    .put("createdAtEpochMs", a.createdAtEpochMs),
            )
        }

        return JSONObject()
            .put("schemaVersion", 1)
            .put("spec", specJson)
            .put("paletteSwatches", swatchesJson)
            .put("assets", assetsJson)
            .put("updatedAtEpochMs", record.updatedAtEpochMs)
    }

    private fun deserialize(root: JSONObject): CharacterIdentityRecord {
        val s = root.getJSONObject("spec")
        val spec = CharacterDesignSpec(
            id = s.getString("id"),
            name = s.getString("name"),
            species = s.optString("species", "human"),
            ageRange = s.optString("ageRange", "young adult"),
            artStyle = s.optString("artStyle", "hand-drawn 2D anime"),
            bodyProportions = s.optString("bodyProportions", "balanced 2D anime proportions"),
            hair = s.getString("hair"),
            facialFeatures = s.optString("facialFeatures", ""),
            clothing = s.getString("clothing"),
            personality = s.optString("personality", ""),
            expressions = s.optJSONArray("expressions").toStringList(),
            intendedActions = s.optJSONArray("intendedActions").toStringList(),
            signatureAccessories = s.optJSONArray("signatureAccessories").toStringList(),
            continuityLocks = s.optJSONArray("continuityLocks").toStringList(),
        )
        val swatches = buildList {
            val arr = root.optJSONArray("paletteSwatches") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                add(CharacterPaletteSwatch(obj.getString("role"), obj.getInt("argbInt")))
            }
        }
        val assets = LinkedHashMap<CharacterSheetKind, StoredCharacterAsset>()
        val assetsArr = root.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until assetsArr.length()) {
            val a = assetsArr.getJSONObject(i)
            val kind = CharacterSheetKind.valueOf(a.getString("sheetKind"))
            assets[kind] = StoredCharacterAsset(
                assetId = a.getString("assetId"),
                sheetKind = kind,
                relativePath = a.getString("relativePath"),
                mimeType = a.getString("mimeType"),
                widthPx = a.getInt("widthPx"),
                heightPx = a.getInt("heightPx"),
                sha256 = a.getString("sha256"),
                providerKind = ArtworkGenerationProviderKind.valueOf(a.getString("providerKind")),
                providerId = a.getString("providerId"),
                modelId = a.getString("modelId"),
                aiDisclosure = a.getString("aiDisclosure"),
                approvedByHuman = a.optBoolean("approvedByHuman", false),
                createdAtEpochMs = a.optLong("createdAtEpochMs", 0L),
            )
        }
        return CharacterIdentityRecord(
            spec = spec,
            paletteSwatches = swatches,
            assets = assets,
            updatedAtEpochMs = root.optLong("updatedAtEpochMs", 0L),
        )
    }
}

private fun JSONArray?.toStringList(): List<String> {
    if (this == null) return emptyList()
    return List(length()) { optString(it) }.filter { it.isNotBlank() }
}

/**
 * Orchestrates original character creation using reference-conditioned generation:
 * 1. Generates canonical [CharacterSheetKind.FRONT_VIEW] first and extracts dominant palette swatches.
 * 2. Passes the front-view raster sheet as an [ArtworkReferenceImage] into every subsequent sheet
 *    (3/4 view, side view, optional back view, expression sheet, mouth-shape sheet, pose sheet).
 * 3. Persists atomic checkpoints after each sheet so partial runs can resume or regenerate a single sheet.
 */
object CharacterCreationPipeline {

    suspend fun createCharacter(
        spec: CharacterDesignSpec,
        providerKind: ArtworkGenerationProviderKind,
        router: ArtworkGenerationRouter,
        store: CharacterIdentityStore,
        includeBackView: Boolean = false,
        stageSizePx: Int = 1024,
        onProgress: ((completed: Int, total: Int, currentSheet: CharacterSheetKind) -> Unit)? = null,
    ): Result<CharacterIdentityRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val sheets = buildList {
                add(CharacterSheetKind.FRONT_VIEW)
                add(CharacterSheetKind.THREE_QUARTER_VIEW)
                add(CharacterSheetKind.SIDE_VIEW)
                if (includeBackView) add(CharacterSheetKind.BACK_VIEW)
                add(CharacterSheetKind.EXPRESSION_SHEET)
                add(CharacterSheetKind.MOUTH_SHAPE_SHEET)
                add(CharacterSheetKind.POSE_REFERENCE)
            }

            val assets = LinkedHashMap<CharacterSheetKind, StoredCharacterAsset>()
            var swatches: List<CharacterPaletteSwatch> = emptyList()
            var frontReference: ArtworkReferenceImage? = null

            sheets.forEachIndexed { idx, sheetKind ->
                onProgress?.invoke(idx, sheets.size, sheetKind)
                val refs = if (sheetKind == CharacterSheetKind.FRONT_VIEW) {
                    emptyList()
                } else {
                    listOfNotNull(frontReference)
                }
                val request = buildSheetRequest(spec, sheetKind, swatches, refs, stageSizePx)
                val generated = router.generate(providerKind, request).getOrThrow()
                val relPath = store.writeAssetBytes(spec.id, sheetKind, generated.imageBytes, generated.mimeType)

                if (sheetKind == CharacterSheetKind.FRONT_VIEW) {
                    frontReference = ArtworkReferenceImage(
                        role = "character-front-view",
                        mimeType = generated.mimeType,
                        bytes = generated.imageBytes,
                        sha256 = generated.sha256,
                    )
                    val decoded = BitmapFactory.decodeByteArray(generated.imageBytes, 0, generated.imageBytes.size)
                    if (decoded != null) {
                        try {
                            swatches = CharacterPaletteExtractor.extract(decoded, maxSwatches = 6)
                        } finally {
                            decoded.recycle()
                        }
                    }
                }

                assets[sheetKind] = StoredCharacterAsset(
                    assetId = "${spec.id}-${sheetKind.name.lowercase().replace('_', '-')}",
                    sheetKind = sheetKind,
                    relativePath = relPath,
                    mimeType = generated.mimeType,
                    widthPx = generated.widthPx,
                    heightPx = generated.heightPx,
                    sha256 = generated.sha256,
                    providerKind = generated.providerKind,
                    providerId = generated.providerId,
                    modelId = generated.modelId,
                    aiDisclosure = generated.aiDisclosure,
                    approvedByHuman = false,
                )

                // Checkpoint after every sheet so interrupted runs preserve completed sheets.
                store.save(
                    CharacterIdentityRecord(
                        spec = spec,
                        paletteSwatches = swatches,
                        assets = assets.toMap(),
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
            }
            onProgress?.invoke(sheets.size, sheets.size, sheets.last())
            store.load(spec.id)!!
        }
    }

    suspend fun regenerateSheet(
        characterId: String,
        sheetKind: CharacterSheetKind,
        providerKind: ArtworkGenerationProviderKind,
        router: ArtworkGenerationRouter,
        store: CharacterIdentityStore,
        stageSizePx: Int = 1024,
        extraDirection: String? = null,
    ): Result<CharacterIdentityRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = store.load(characterId)
                ?: throw IllegalArgumentException("Unknown character ID: $characterId")
            val refs = if (sheetKind == CharacterSheetKind.FRONT_VIEW) {
                emptyList()
            } else {
                store.loadReferenceImages(characterId, listOf(CharacterSheetKind.FRONT_VIEW))
            }
            val request = buildSheetRequest(
                spec = existing.spec,
                sheetKind = sheetKind,
                swatches = existing.paletteSwatches,
                references = refs,
                stageSizePx = stageSizePx,
                extraDirection = extraDirection,
            )
            val generated = router.generate(providerKind, request, allowCache = false).getOrThrow()
            val relPath = store.writeAssetBytes(characterId, sheetKind, generated.imageBytes, generated.mimeType)
            val updatedSwatches = if (sheetKind == CharacterSheetKind.FRONT_VIEW) {
                val decoded = BitmapFactory.decodeByteArray(generated.imageBytes, 0, generated.imageBytes.size)
                if (decoded != null) {
                    try {
                        CharacterPaletteExtractor.extract(decoded, maxSwatches = 6)
                    } finally {
                        decoded.recycle()
                    }
                } else {
                    existing.paletteSwatches
                }
            } else {
                existing.paletteSwatches
            }
            val updatedAssets = existing.assets.toMutableMap()
            updatedAssets[sheetKind] = StoredCharacterAsset(
                assetId = "${existing.spec.id}-${sheetKind.name.lowercase().replace('_', '-')}",
                sheetKind = sheetKind,
                relativePath = relPath,
                mimeType = generated.mimeType,
                widthPx = generated.widthPx,
                heightPx = generated.heightPx,
                sha256 = generated.sha256,
                providerKind = generated.providerKind,
                providerId = generated.providerId,
                modelId = generated.modelId,
                aiDisclosure = generated.aiDisclosure,
                approvedByHuman = false,
            )
            val updated = existing.copy(
                paletteSwatches = updatedSwatches,
                assets = updatedAssets,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            store.save(updated)
            updated
        }
    }

    internal fun buildSheetRequest(
        spec: CharacterDesignSpec,
        sheetKind: CharacterSheetKind,
        swatches: List<CharacterPaletteSwatch>,
        references: List<ArtworkReferenceImage>,
        stageSizePx: Int,
        extraDirection: String? = null,
    ): ArtworkGenerationRequest {
        val prompt = buildString {
            append(sheetKind.promptDirective)
            append(" Character: ${spec.visualIdentitySummary()}")
            if (sheetKind == CharacterSheetKind.EXPRESSION_SHEET && spec.expressions.isNotEmpty()) {
                append(" Expressions to include: ${spec.expressions.joinToString(", ")}.")
            }
            if (sheetKind == CharacterSheetKind.POSE_REFERENCE && spec.intendedActions.isNotEmpty()) {
                append(" Action poses to illustrate: ${spec.intendedActions.joinToString(", ")}.")
            }
            if (swatches.isNotEmpty()) {
                append(" Locked palette swatches: ${swatches.joinToString(", ") { "${it.role}=${it.hex}" }}.")
            }
            if (!extraDirection.isNullOrBlank()) {
                append(" Director note: ${extraDirection.trim()}.")
            }
        }
        return ArtworkGenerationRequest(
            purpose = sheetKind.purpose,
            prompt = prompt,
            negativePrompt = "3D render, photorealistic, text labels, watermark, inconsistent outfit, extra limbs",
            widthPx = stageSizePx.coerceIn(256, 2048),
            heightPx = stageSizePx.coerceIn(256, 2048),
            styleProfile = spec.artStyle,
            transparentBackground = false,
            referenceImages = references,
            subjectId = spec.id,
        )
    }
}

package com.sarim.frameoverlay.generation

import android.content.Context
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

enum class EnvironmentLayerRole(val defaultOrder: Int, val defaultTransparent: Boolean) {
    SKY(0, false),
    DISTANT_SCENERY(1, true),
    MOUNTAINS(2, true),
    BUILDINGS(3, true),
    TREES_FOLIAGE(4, true),
    GROUND(5, true),
    PROPS(6, true),
    FOREGROUND_ELEMENTS(7, true),
    LIGHTING_ATMOSPHERE(8, true),
}

/**
 * Declares genuine environmental animation intent so scenes animate leaves, water, fire,
 * light pulses, and floating particles instead of panning static artwork.
 */
enum class EnvironmentMotionType {
    STATIC,
    WIND_SWAY,
    WATER_FLOW,
    SMOKE_DRIFT,
    FIRE_FLICKER,
    CLOUD_DRIFT,
    LIGHT_PULSE,
    PARTICLE_FLOAT,
}

data class EnvironmentLayerSpec(
    val layerId: String,
    val name: String,
    val role: EnvironmentLayerRole,
    val order: Int = role.defaultOrder,
    val description: String,
    val transparentBackground: Boolean = role.defaultTransparent,
    val motionType: EnvironmentMotionType = EnvironmentMotionType.STATIC,
    val motionNotes: String? = null,
) {
    init {
        require(SAFE_ID_REGEX.matches(layerId)) { "Environment layerId '$layerId' must match ${SAFE_ID_REGEX.pattern}." }
        require(name.isNotBlank()) { "Environment layer name must not be blank." }
        require(description.isNotBlank()) { "Environment layer description must not be blank." }
    }

    companion object {
        private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    }
}

data class PropSpec(
    val propId: String,
    val name: String,
    val description: String,
    val interactive: Boolean = true,
    val motionType: EnvironmentMotionType = EnvironmentMotionType.STATIC,
) {
    init {
        require(SAFE_ID_REGEX.matches(propId)) { "Prop id '$propId' must match ${SAFE_ID_REGEX.pattern}." }
        require(name.isNotBlank()) { "Prop name must not be blank." }
        require(description.isNotBlank()) { "Prop description must not be blank." }
    }

    companion object {
        private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    }
}

data class EnvironmentDesignSpec(
    val id: String,
    val name: String,
    val artStyle: String = "hand-drawn 2D anime background painting, rich painterly foliage, clean depth separation",
    val lightingMood: String = "soft dappled moonlight with bioluminescent glow",
    val timeOfDay: String = "twilight",
    val colorDirection: String = "deep forest indigos, emerald shadows, luminous cyan-gold accents",
    val layers: List<EnvironmentLayerSpec>,
    val props: List<PropSpec> = emptyList(),
) {
    init {
        require(SAFE_ID_REGEX.matches(id)) { "Environment id '$id' must match ${SAFE_ID_REGEX.pattern}." }
        require(name.isNotBlank()) { "Environment name must not be blank." }
        require(layers.isNotEmpty()) { "Environment must declare at least one layer." }
        require(layers.map { it.layerId }.distinct().size == layers.size) { "Duplicate environment layerId." }
        require(props.map { it.propId }.distinct().size == props.size) { "Duplicate propId." }
    }

    companion object {
        private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$")
    }
}

data class StoredEnvironmentAsset(
    val assetId: String,
    val targetId: String,
    val isProp: Boolean,
    val roleName: String,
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

data class EnvironmentKitRecord(
    val spec: EnvironmentDesignSpec,
    val layerAssets: Map<String, StoredEnvironmentAsset>,
    val propAssets: Map<String, StoredEnvironmentAsset>,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
) {
    fun toAnimationLayerPlans(): List<AnimationLayerPlan> =
        spec.layers.sortedBy { it.order }.map { layer ->
            AnimationLayerPlan(
                id = layer.layerId,
                name = layer.name,
                order = layer.order,
                role = layer.role.name.lowercase(),
            )
        }

    fun toAnimationAssetPlans(): List<AnimationAssetPlan> =
        (layerAssets.values + propAssets.values).map { asset ->
            AnimationAssetPlan(
                id = asset.assetId,
                role = if (asset.isProp) "prop-${asset.roleName}" else "environment-${asset.roleName}",
                mimeType = asset.mimeType,
                origin = if (asset.providerKind == ArtworkGenerationProviderKind.USER_IMPORTED) {
                    AnimationAssetOrigin.IMPORTED
                } else {
                    AnimationAssetOrigin.AI_GENERATED
                },
                relativePath = asset.relativePath,
                sha256 = asset.sha256,
                aiDisclosure = asset.aiDisclosure,
                referenceOnly = false,
                incorporated = true,
            )
        }
}

/**
 * Persistent disk-backed environment and prop artwork library stored inside app-private
 * `filesDir/animation-assets/environments/<envId>/`.
 */
class EnvironmentLibraryStore(
    private val assetsRoot: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "animation-assets"))

    private val environmentsRoot: File get() = File(assetsRoot, "environments")

    fun writeAssetBytes(
        environmentId: String,
        subFolder: String,
        targetId: String,
        bytes: ByteArray,
        mimeType: String,
    ): String {
        val ext = mimeToFileExtension(mimeType)
        val relativePath = "environments/$environmentId/$subFolder/$targetId.$ext"
        val dest = resolveSafe(relativePath)
        dest.parentFile?.mkdirs()
        val temp = File(dest.parentFile, "${dest.name}.tmp.${abs(System.nanoTime())}")
        FileOutputStream(temp).use { it.write(bytes) }
        if (dest.exists()) dest.delete()
        check(temp.renameTo(dest)) { "Could not commit environment asset $relativePath." }
        return relativePath
    }

    fun save(record: EnvironmentKitRecord) {
        val file = kitFile(record.spec.id)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp.${abs(System.nanoTime())}")
        temp.writeText(serialize(record).toString(2), Charsets.UTF_8)
        if (file.exists()) file.delete()
        check(temp.renameTo(file)) { "Could not commit environment kit ${record.spec.id}." }
    }

    fun load(environmentId: String): EnvironmentKitRecord? {
        val file = kitFile(environmentId)
        if (!file.isFile) return null
        return runCatching { deserialize(JSONObject(file.readText(Charsets.UTF_8))) }.getOrNull()
    }

    fun listAll(): List<EnvironmentKitRecord> {
        if (!environmentsRoot.isDirectory) return emptyList()
        return environmentsRoot.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { load(it.name) }
            ?.sortedBy { it.spec.name.lowercase() }
            .orEmpty()
    }

    fun loadStyleReferenceImage(environmentId: String): ArtworkReferenceImage? {
        val record = load(environmentId) ?: return null
        val skyLayerId = record.spec.layers.minByOrNull { it.order }?.layerId ?: return null
        val asset = record.layerAssets[skyLayerId] ?: return null
        val file = resolveSafe(asset.relativePath)
        if (!file.isFile) return null
        val bytes = file.readBytes()
        if (sha256Hex(bytes) != asset.sha256) return null
        return ArtworkReferenceImage(
            role = "environment-style-anchor",
            mimeType = asset.mimeType,
            bytes = bytes,
            sha256 = asset.sha256,
        )
    }

    private fun kitFile(environmentId: String): File =
        resolveSafe("environments/$environmentId/environment.json")

    private fun resolveSafe(relativePath: String): File {
        val canonicalRoot = assetsRoot.canonicalFile
        val resolved = File(canonicalRoot, relativePath).canonicalFile
        require(resolved.path.startsWith(canonicalRoot.path + File.separator)) {
            "Environment path escapes app-private animation-assets: $relativePath"
        }
        return resolved
    }

    private fun serialize(record: EnvironmentKitRecord): JSONObject {
        val spec = record.spec
        val layersArr = JSONArray()
        spec.layers.forEach { l ->
            layersArr.put(
                JSONObject()
                    .put("layerId", l.layerId)
                    .put("name", l.name)
                    .put("role", l.role.name)
                    .put("order", l.order)
                    .put("description", l.description)
                    .put("transparentBackground", l.transparentBackground)
                    .put("motionType", l.motionType.name)
                    .put("motionNotes", l.motionNotes ?: JSONObject.NULL),
            )
        }
        val propsArr = JSONArray()
        spec.props.forEach { p ->
            propsArr.put(
                JSONObject()
                    .put("propId", p.propId)
                    .put("name", p.name)
                    .put("description", p.description)
                    .put("interactive", p.interactive)
                    .put("motionType", p.motionType.name),
            )
        }
        val specJson = JSONObject()
            .put("id", spec.id)
            .put("name", spec.name)
            .put("artStyle", spec.artStyle)
            .put("lightingMood", spec.lightingMood)
            .put("timeOfDay", spec.timeOfDay)
            .put("colorDirection", spec.colorDirection)
            .put("layers", layersArr)
            .put("props", propsArr)

        val assetsArr = JSONArray()
        (record.layerAssets.values + record.propAssets.values).forEach { a ->
            assetsArr.put(
                JSONObject()
                    .put("assetId", a.assetId)
                    .put("targetId", a.targetId)
                    .put("isProp", a.isProp)
                    .put("roleName", a.roleName)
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
            .put("assets", assetsArr)
            .put("updatedAtEpochMs", record.updatedAtEpochMs)
    }

    private fun deserialize(root: JSONObject): EnvironmentKitRecord {
        val s = root.getJSONObject("spec")
        val layers = buildList {
            val arr = s.getJSONArray("layers")
            for (i in 0 until arr.length()) {
                val l = arr.getJSONObject(i)
                add(
                    EnvironmentLayerSpec(
                        layerId = l.getString("layerId"),
                        name = l.getString("name"),
                        role = EnvironmentLayerRole.valueOf(l.getString("role")),
                        order = l.getInt("order"),
                        description = l.getString("description"),
                        transparentBackground = l.optBoolean("transparentBackground", true),
                        motionType = EnvironmentMotionType.valueOf(l.optString("motionType", "STATIC")),
                        motionNotes = l.optString("motionNotes", "").ifBlank { null },
                    ),
                )
            }
        }
        val props = buildList {
            val arr = s.optJSONArray("props") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                add(
                    PropSpec(
                        propId = p.getString("propId"),
                        name = p.getString("name"),
                        description = p.getString("description"),
                        interactive = p.optBoolean("interactive", true),
                        motionType = EnvironmentMotionType.valueOf(p.optString("motionType", "STATIC")),
                    ),
                )
            }
        }
        val spec = EnvironmentDesignSpec(
            id = s.getString("id"),
            name = s.getString("name"),
            artStyle = s.optString("artStyle", "hand-drawn 2D anime background"),
            lightingMood = s.optString("lightingMood", ""),
            timeOfDay = s.optString("timeOfDay", ""),
            colorDirection = s.optString("colorDirection", ""),
            layers = layers,
            props = props,
        )
        val layerAssets = LinkedHashMap<String, StoredEnvironmentAsset>()
        val propAssets = LinkedHashMap<String, StoredEnvironmentAsset>()
        val assetsArr = root.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until assetsArr.length()) {
            val a = assetsArr.getJSONObject(i)
            val stored = StoredEnvironmentAsset(
                assetId = a.getString("assetId"),
                targetId = a.getString("targetId"),
                isProp = a.getBoolean("isProp"),
                roleName = a.getString("roleName"),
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
            if (stored.isProp) propAssets[stored.targetId] = stored else layerAssets[stored.targetId] = stored
        }
        return EnvironmentKitRecord(
            spec = spec,
            layerAssets = layerAssets,
            propAssets = propAssets,
            updatedAtEpochMs = root.optLong("updatedAtEpochMs", 0L),
        )
    }
}

/**
 * Generates separated environment layers (sky -> distant -> midground -> ground -> foreground -> lighting)
 * and interactive props, anchoring every subsequent layer to the establishing backdrop for art-direction consistency.
 */
object EnvironmentCreationPipeline {

    suspend fun createEnvironment(
        spec: EnvironmentDesignSpec,
        providerKind: ArtworkGenerationProviderKind,
        router: ArtworkGenerationRouter,
        store: EnvironmentLibraryStore,
        widthPx: Int = 1280,
        heightPx: Int = 720,
        propSizePx: Int = 512,
        onProgress: ((completed: Int, total: Int, label: String) -> Unit)? = null,
    ): Result<EnvironmentKitRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val orderedLayers = spec.layers.sortedBy { it.order }
            val totalItems = orderedLayers.size + spec.props.size
            val layerAssets = LinkedHashMap<String, StoredEnvironmentAsset>()
            val propAssets = LinkedHashMap<String, StoredEnvironmentAsset>()
            var styleAnchor: ArtworkReferenceImage? = null
            var completed = 0

            orderedLayers.forEach { layer ->
                onProgress?.invoke(completed, totalItems, layer.name)
                val refs = listOfNotNull(styleAnchor)
                val req = buildLayerRequest(spec, layer, refs, widthPx, heightPx)
                val generated = router.generate(providerKind, req).getOrThrow()
                val relPath = store.writeAssetBytes(spec.id, "layers", layer.layerId, generated.imageBytes, generated.mimeType)

                if (styleAnchor == null) {
                    styleAnchor = ArtworkReferenceImage(
                        role = "environment-style-anchor",
                        mimeType = generated.mimeType,
                        bytes = generated.imageBytes,
                        sha256 = generated.sha256,
                    )
                }

                layerAssets[layer.layerId] = StoredEnvironmentAsset(
                    assetId = "${spec.id}-layer-${layer.layerId}",
                    targetId = layer.layerId,
                    isProp = false,
                    roleName = layer.role.name.lowercase(),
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
                completed++
                store.save(
                    EnvironmentKitRecord(
                        spec = spec,
                        layerAssets = layerAssets.toMap(),
                        propAssets = propAssets.toMap(),
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
            }

            spec.props.forEach { prop ->
                onProgress?.invoke(completed, totalItems, prop.name)
                val refs = listOfNotNull(styleAnchor)
                val req = buildPropRequest(spec, prop, refs, propSizePx)
                val generated = router.generate(providerKind, req).getOrThrow()
                val relPath = store.writeAssetBytes(spec.id, "props", prop.propId, generated.imageBytes, generated.mimeType)
                propAssets[prop.propId] = StoredEnvironmentAsset(
                    assetId = "${spec.id}-prop-${prop.propId}",
                    targetId = prop.propId,
                    isProp = true,
                    roleName = prop.propId,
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
                completed++
                store.save(
                    EnvironmentKitRecord(
                        spec = spec,
                        layerAssets = layerAssets.toMap(),
                        propAssets = propAssets.toMap(),
                        updatedAtEpochMs = System.currentTimeMillis(),
                    ),
                )
            }
            onProgress?.invoke(totalItems, totalItems, spec.name)
            store.load(spec.id)!!
        }
    }

    suspend fun regenerateLayer(
        environmentId: String,
        layerId: String,
        providerKind: ArtworkGenerationProviderKind,
        router: ArtworkGenerationRouter,
        store: EnvironmentLibraryStore,
        widthPx: Int = 1280,
        heightPx: Int = 720,
    ): Result<EnvironmentKitRecord> = withContext(Dispatchers.IO) {
        runCatching {
            val existing = store.load(environmentId)
                ?: throw IllegalArgumentException("Unknown environment ID: $environmentId")
            val layer = existing.spec.layers.firstOrNull { it.layerId == layerId }
                ?: throw IllegalArgumentException("Unknown layer ID: $layerId")
            val anchor = if (existing.spec.layers.minByOrNull { it.order }?.layerId == layerId) {
                null
            } else {
                store.loadStyleReferenceImage(environmentId)
            }
            val generated = router.generate(
                providerKind,
                buildLayerRequest(existing.spec, layer, listOfNotNull(anchor), widthPx, heightPx),
                allowCache = false,
            ).getOrThrow()
            val relPath = store.writeAssetBytes(environmentId, "layers", layerId, generated.imageBytes, generated.mimeType)
            val updatedLayers = existing.layerAssets.toMutableMap()
            updatedLayers[layerId] = StoredEnvironmentAsset(
                assetId = "${existing.spec.id}-layer-$layerId",
                targetId = layerId,
                isProp = false,
                roleName = layer.role.name.lowercase(),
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
            val updated = existing.copy(layerAssets = updatedLayers, updatedAtEpochMs = System.currentTimeMillis())
            store.save(updated)
            updated
        }
    }

    internal fun buildLayerRequest(
        spec: EnvironmentDesignSpec,
        layer: EnvironmentLayerSpec,
        references: List<ArtworkReferenceImage>,
        widthPx: Int,
        heightPx: Int,
    ): ArtworkGenerationRequest {
        val motionClause = if (layer.motionType != EnvironmentMotionType.STATIC) {
            " Design forms cleanly separated for 2D animation (${layer.motionType.name.lowercase().replace('_', ' ')}${layer.motionNotes?.let { ": $it" }.orEmpty()})."
        } else {
            ""
        }
        return ArtworkGenerationRequest(
            purpose = ArtworkGenerationPurpose.ENVIRONMENT_LAYER,
            prompt = "Separated 2D animation environment layer '${layer.name}' (${layer.role.name.lowercase().replace('_', ' ')}) for '${spec.name}'. " +
                "Details: ${layer.description}. Time: ${spec.timeOfDay}. Lighting: ${spec.lightingMood}. Color direction: ${spec.colorDirection}.$motionClause " +
                "No characters in this layer.",
            negativePrompt = "characters, people, text, watermark, 3D CGI, photorealistic",
            widthPx = widthPx.coerceIn(256, 2048),
            heightPx = heightPx.coerceIn(256, 2048),
            styleProfile = spec.artStyle,
            transparentBackground = layer.transparentBackground,
            referenceImages = references,
            sceneId = spec.id,
        )
    }

    internal fun buildPropRequest(
        spec: EnvironmentDesignSpec,
        prop: PropSpec,
        references: List<ArtworkReferenceImage>,
        propSizePx: Int,
    ): ArtworkGenerationRequest = ArtworkGenerationRequest(
        purpose = ArtworkGenerationPurpose.PROP_ASSET,
        prompt = "Isolated 2D animation prop '${prop.name}' belonging to '${spec.name}'. " +
            "Details: ${prop.description}. Match lighting (${spec.lightingMood}) and color direction (${spec.colorDirection})." +
            if (prop.motionType != EnvironmentMotionType.STATIC) {
                " Structured cleanly for ${prop.motionType.name.lowercase().replace('_', ' ')} animation."
            } else {
                ""
            },
        negativePrompt = "characters, background clutter, text, watermark, 3D CGI",
        widthPx = propSizePx.coerceIn(128, 1024),
        heightPx = propSizePx.coerceIn(128, 1024),
        styleProfile = spec.artStyle,
        transparentBackground = true,
        referenceImages = references,
        sceneId = spec.id,
    )
}

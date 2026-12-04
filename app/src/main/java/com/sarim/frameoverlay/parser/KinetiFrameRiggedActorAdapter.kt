package com.sarim.frameoverlay.parser

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.donnclab.kinetiframe.AppContainer
import com.donnclab.kinetiframe.actors.domain.ActorTemplateContract
import com.donnclab.kinetiframe.actors.rig.texture.RigAssetManager
import com.donnclab.kinetiframe.core.actor.artwork.ActorArtworkKey
import com.donnclab.kinetiframe.core.actor.artwork.ArtworkAlignment
import com.donnclab.kinetiframe.core.actor.artwork.ArtworkVariant
import com.donnclab.kinetiframe.core.actor.artwork.TextureBinding
import com.donnclab.kinetiframe.core.actor.document.ActorManifest
import com.donnclab.kinetiframe.core.actor.document.ActorRevision
import com.donnclab.kinetiframe.core.actor.document.PerformanceDocument
import com.donnclab.kinetiframe.core.actor.document.PerformanceLimits
import com.donnclab.kinetiframe.core.actor.motion.ActorPoseKey
import com.donnclab.kinetiframe.core.actor.motion.CurveInterpolation
import com.donnclab.kinetiframe.core.actor.motion.PerformancePlayback
import com.donnclab.kinetiframe.core.actor.motion.RootMotionCurve
import com.donnclab.kinetiframe.core.actor.motion.RootMotionPoint
import com.donnclab.kinetiframe.core.actor.rigging.ActorView
import com.donnclab.kinetiframe.core.actor.rigging.BoneArtwork
import com.donnclab.kinetiframe.core.actor.rigging.BoneDisplay
import com.donnclab.kinetiframe.core.actor.rigging.BoneHierarchy
import com.donnclab.kinetiframe.core.actor.rigging.BoneNode
import com.donnclab.kinetiframe.core.actor.rigging.BoneRest
import com.donnclab.kinetiframe.core.actor.rigging.SceneGraph
import com.donnclab.kinetiframe.core.actor.rigging.Transform
import com.donnclab.kinetiframe.core.actor.validation.ActorGraphValidation
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.core.document.ActorPlacementReference
import com.donnclab.kinetiframe.core.document.ProjectDocument
import com.donnclab.kinetiframe.core.geometry.Point2
import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Species-agnostic native rig definition parsed from a subject's [AnimationSubjectPlan.rigDefinitionAssetId]
 * JSON asset. Maps directly to KinetiFrame's verified [SceneGraph], [BoneNode], [TextureBinding],
 * and [ArtworkVariant] APIs without imposing any human-only skeleton.
 */
data class KinetiFrameRigDefinition(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val templateId: String = ActorManifest.CUSTOM_TEMPLATE_ID,
    val displayName: String? = null,
    val bones: List<KinetiFrameRigBoneSpec>,
    val placement: KinetiFrameRigPlacementSpec = KinetiFrameRigPlacementSpec(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class KinetiFrameRigBoneSpec(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val length: Float,
    val x: Float = 0f,
    val y: Float = 0f,
    val rotationDegrees: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val ikChainRootId: String? = null,
    val drawOrder: Int = 0,
    val visible: Boolean = true,
    val artworkAssetId: String? = null,
    val pivotX: Float = 0f,
    val pivotY: Float = 0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val artworkRotationDegrees: Float = 0f,
    val artworkScale: Float = 1f,
    val variants: List<KinetiFrameRigVariantSpec> = emptyList(),
)

data class KinetiFrameRigVariantSpec(
    val id: String,
    val name: String,
    val artworkAssetId: String,
    val pivotX: Float = 0f,
    val pivotY: Float = 0f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val artworkRotationDegrees: Float = 0f,
    val artworkScale: Float = 1f,
)

data class KinetiFrameRigPlacementSpec(
    val zIndex: Int? = null,
    val x: Float = 0f,
    val y: Float = 0f,
    val rotationDegrees: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val playback: PerformancePlayback = PerformancePlayback.END_HOLD,
    val poseInterpolation: CurveInterpolation = CurveInterpolation.SMOOTH,
) {
    fun toTransform(): Transform = Transform(
        translation = Point2(x, y),
        rotationDegrees = rotationDegrees,
        stretch = Point2(scaleX, scaleY),
    )
}

data class ImportedNativeActor(
    val subjectId: String,
    val manifest: ActorManifest,
    val revision: ActorRevision,
    val definition: KinetiFrameRigDefinition,
    val usedAssetIds: Set<String>,
)

object KinetiFrameRigDefinitionParser {
    private val VARIANT_ID_PATTERN = Regex("^[A-Za-z0-9_-]{1,80}$")
    private val STORAGE_ID_PATTERN = Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$")
    private const val MIN_ARTWORK_SCALE = 0.001f
    private const val MAX_ARTWORK_SCALE = 100f

    fun parse(jsonText: String): KinetiFrameRigDefinition {
        val root = JSONObject(jsonText.trim())
        val schemaVersion = root.optInt("schemaVersion", -1)
        require(schemaVersion == KinetiFrameRigDefinition.CURRENT_SCHEMA_VERSION) {
            "Unsupported native rig definition schemaVersion: $schemaVersion."
        }
        val templateId = root.optString("templateId", ActorManifest.CUSTOM_TEMPLATE_ID)
            .trim()
            .ifEmpty { ActorManifest.CUSTOM_TEMPLATE_ID }
        require(STORAGE_ID_PATTERN.matches(templateId)) {
            "Invalid rig templateId: '$templateId'."
        }
        val displayName = if (root.has("displayName") && !root.isNull("displayName")) {
            root.optString("displayName").trim().ifEmpty { null }
        } else {
            null
        }
        val bonesArray = root.optJSONArray("bones")
            ?: throw IllegalArgumentException("Rig definition JSON must contain a 'bones' array.")
        val bones = List(bonesArray.length()) { index ->
            parseBone(bonesArray.getJSONObject(index))
        }
        val placement = root.optJSONObject("placement")?.let(::parsePlacement) ?: KinetiFrameRigPlacementSpec()
        return KinetiFrameRigDefinition(
            schemaVersion = schemaVersion,
            templateId = templateId,
            displayName = displayName,
            bones = bones,
            placement = placement,
        ).also(::validate)
    }

    fun toJson(definition: KinetiFrameRigDefinition): JSONObject {
        validate(definition)
        return JSONObject()
            .put("schemaVersion", definition.schemaVersion)
            .put("templateId", definition.templateId)
            .put("displayName", definition.displayName ?: JSONObject.NULL)
            .put("bones", JSONArray().apply {
                definition.bones.forEach { bone ->
                    put(
                        JSONObject()
                            .put("id", bone.id)
                            .put("name", bone.name)
                            .put("parentId", bone.parentId ?: JSONObject.NULL)
                            .put("length", bone.length.toDouble())
                            .put("x", bone.x.toDouble())
                            .put("y", bone.y.toDouble())
                            .put("rotationDegrees", bone.rotationDegrees.toDouble())
                            .put("scaleX", bone.scaleX.toDouble())
                            .put("scaleY", bone.scaleY.toDouble())
                            .put("ikChainRootId", bone.ikChainRootId ?: JSONObject.NULL)
                            .put("drawOrder", bone.drawOrder)
                            .put("visible", bone.visible)
                            .put("artworkAssetId", bone.artworkAssetId ?: JSONObject.NULL)
                            .put("pivotX", bone.pivotX.toDouble())
                            .put("pivotY", bone.pivotY.toDouble())
                            .put("offsetX", bone.offsetX.toDouble())
                            .put("offsetY", bone.offsetY.toDouble())
                            .put("artworkRotationDegrees", bone.artworkRotationDegrees.toDouble())
                            .put("artworkScale", bone.artworkScale.toDouble())
                            .put("variants", JSONArray().apply {
                                bone.variants.forEach { variant ->
                                    put(
                                        JSONObject()
                                            .put("id", variant.id)
                                            .put("name", variant.name)
                                            .put("artworkAssetId", variant.artworkAssetId)
                                            .put("pivotX", variant.pivotX.toDouble())
                                            .put("pivotY", variant.pivotY.toDouble())
                                            .put("offsetX", variant.offsetX.toDouble())
                                            .put("offsetY", variant.offsetY.toDouble())
                                            .put("artworkRotationDegrees", variant.artworkRotationDegrees.toDouble())
                                            .put("artworkScale", variant.artworkScale.toDouble()),
                                    )
                                }
                            }),
                    )
                }
            })
            .put(
                "placement",
                JSONObject()
                    .put("zIndex", definition.placement.zIndex ?: JSONObject.NULL)
                    .put("x", definition.placement.x.toDouble())
                    .put("y", definition.placement.y.toDouble())
                    .put("rotationDegrees", definition.placement.rotationDegrees.toDouble())
                    .put("scaleX", definition.placement.scaleX.toDouble())
                    .put("scaleY", definition.placement.scaleY.toDouble())
                    .put("playback", definition.placement.playback.name)
                    .put("poseInterpolation", definition.placement.poseInterpolation.name),
            )
    }

    fun validate(definition: KinetiFrameRigDefinition) {
        require(definition.schemaVersion == KinetiFrameRigDefinition.CURRENT_SCHEMA_VERSION) {
            "Unsupported native rig definition schemaVersion: ${definition.schemaVersion}."
        }
        require(STORAGE_ID_PATTERN.matches(definition.templateId)) {
            "Invalid rig templateId: '${definition.templateId}'."
        }
        require(definition.bones.isNotEmpty()) { "Rig definition must contain at least one bone." }

        val byId = LinkedHashMap<String, KinetiFrameRigBoneSpec>(definition.bones.size)
        definition.bones.forEach { bone ->
            require(bone.id.isNotBlank()) { "Rig bone ID must not be blank." }
            require(bone.name.isNotBlank()) { "Rig bone '${bone.id}' must have a name." }
            require(byId.put(bone.id, bone) == null) { "Duplicate rig bone ID: '${bone.id}'." }
            require(bone.length.isFinite() && bone.length > 0f) {
                "Rig bone '${bone.id}' length must be finite and positive."
            }
            require(
                listOf(bone.x, bone.y, bone.rotationDegrees, bone.scaleX, bone.scaleY).all(Float::isFinite) &&
                    bone.scaleX != 0f && bone.scaleY != 0f,
            ) {
                "Rig bone '${bone.id}' has an invalid rest transform."
            }
            require(
                listOf(
                    bone.pivotX,
                    bone.pivotY,
                    bone.offsetX,
                    bone.offsetY,
                    bone.artworkRotationDegrees,
                    bone.artworkScale,
                ).all(Float::isFinite) && bone.artworkScale in MIN_ARTWORK_SCALE..MAX_ARTWORK_SCALE,
            ) {
                "Rig bone '${bone.id}' has an invalid artwork alignment."
            }
            val seenVariants = mutableSetOf<String>()
            bone.variants.forEach { variant ->
                require(VARIANT_ID_PATTERN.matches(variant.id)) {
                    "Rig bone '${bone.id}' has invalid variant ID '${variant.id}'."
                }
                require(seenVariants.add(variant.id)) {
                    "Rig bone '${bone.id}' repeats variant ID '${variant.id}'."
                }
                require(variant.name.isNotBlank() && variant.name.length <= 60) {
                    "Rig bone '${bone.id}' variant '${variant.id}' needs a 1–60 character name."
                }
                require(variant.artworkAssetId.isNotBlank()) {
                    "Rig bone '${bone.id}' variant '${variant.id}' needs an artworkAssetId."
                }
                require(
                    listOf(
                        variant.pivotX,
                        variant.pivotY,
                        variant.offsetX,
                        variant.offsetY,
                        variant.artworkRotationDegrees,
                        variant.artworkScale,
                    ).all(Float::isFinite) && variant.artworkScale in MIN_ARTWORK_SCALE..MAX_ARTWORK_SCALE,
                ) {
                    "Rig bone '${bone.id}' variant '${variant.id}' has an invalid artwork alignment."
                }
            }
        }

        val roots = definition.bones.filter { it.parentId == null }
        require(roots.isNotEmpty()) { "Rig definition must contain at least one root bone (parentId = null)." }
        definition.bones.forEach { bone ->
            bone.parentId?.let { parentId ->
                require(parentId in byId) { "Rig bone '${bone.id}' references unknown parent '$parentId'." }
            }
            bone.ikChainRootId?.let { ikRoot ->
                require(ikRoot == bone.parentId && ikRoot in byId) {
                    "Rig bone '${bone.id}' ikChainRootId must match its parent bone."
                }
            }
            val visited = mutableSetOf<String>()
            var current: String? = bone.id
            while (current != null) {
                require(visited.add(current)) { "Rig bone hierarchy contains a cycle at '$current'." }
                current = byId.getValue(current).parentId
            }
        }

        val hasArtwork = definition.bones.any { !it.artworkAssetId.isNullOrBlank() || it.variants.isNotEmpty() }
        require(hasArtwork) {
            "Rig definition must attach at least one original raster artwork asset; geometric placeholders are not allowed."
        }

        val p = definition.placement
        require(
            listOf(p.x, p.y, p.rotationDegrees, p.scaleX, p.scaleY).all(Float::isFinite) &&
                p.scaleX != 0f && p.scaleY != 0f,
        ) {
            "Rig placement transform contains invalid values."
        }
    }

    fun referencedArtworkAssetIds(definition: KinetiFrameRigDefinition): Set<String> = buildSet {
        definition.bones.forEach { bone ->
            bone.artworkAssetId?.takeIf { it.isNotBlank() }?.let(::add)
            bone.variants.forEach { variant -> add(variant.artworkAssetId) }
        }
    }

    private fun parseBone(obj: JSONObject): KinetiFrameRigBoneSpec {
        val variantsArray = obj.optJSONArray("variants")
        val variants = if (variantsArray == null) {
            emptyList()
        } else {
            List(variantsArray.length()) { index -> parseVariant(variantsArray.getJSONObject(index)) }
        }
        return KinetiFrameRigBoneSpec(
            id = obj.optString("id", "").trim(),
            name = obj.optString("name", "").trim(),
            parentId = obj.optNullableString("parentId"),
            length = obj.optDouble("length", Double.NaN).toFloat(),
            x = obj.optDouble("x", 0.0).toFloat(),
            y = obj.optDouble("y", 0.0).toFloat(),
            rotationDegrees = obj.optDouble("rotationDegrees", 0.0).toFloat(),
            scaleX = obj.optDouble("scaleX", 1.0).toFloat(),
            scaleY = obj.optDouble("scaleY", 1.0).toFloat(),
            ikChainRootId = obj.optNullableString("ikChainRootId"),
            drawOrder = obj.optInt("drawOrder", 0),
            visible = obj.optBoolean("visible", true),
            artworkAssetId = obj.optNullableString("artworkAssetId"),
            pivotX = obj.optDouble("pivotX", 0.0).toFloat(),
            pivotY = obj.optDouble("pivotY", 0.0).toFloat(),
            offsetX = obj.optDouble("offsetX", 0.0).toFloat(),
            offsetY = obj.optDouble("offsetY", 0.0).toFloat(),
            artworkRotationDegrees = obj.optDouble("artworkRotationDegrees", 0.0).toFloat(),
            artworkScale = obj.optDouble("artworkScale", 1.0).toFloat(),
            variants = variants,
        )
    }

    private fun parseVariant(obj: JSONObject): KinetiFrameRigVariantSpec = KinetiFrameRigVariantSpec(
        id = obj.optString("id", "").trim(),
        name = obj.optString("name", "").trim(),
        artworkAssetId = obj.optString("artworkAssetId", "").trim(),
        pivotX = obj.optDouble("pivotX", 0.0).toFloat(),
        pivotY = obj.optDouble("pivotY", 0.0).toFloat(),
        offsetX = obj.optDouble("offsetX", 0.0).toFloat(),
        offsetY = obj.optDouble("offsetY", 0.0).toFloat(),
        artworkRotationDegrees = obj.optDouble("artworkRotationDegrees", 0.0).toFloat(),
        artworkScale = obj.optDouble("artworkScale", 1.0).toFloat(),
    )

    private fun parsePlacement(obj: JSONObject): KinetiFrameRigPlacementSpec {
        val zIndex = if (obj.has("zIndex") && !obj.isNull("zIndex")) obj.getInt("zIndex") else null
        val playback = obj.optNullableString("playback")?.let { raw ->
            runCatching { PerformancePlayback.valueOf(raw.trim().uppercase()) }.getOrElse {
                throw IllegalArgumentException("Unsupported rig placement playback mode: '$raw'.")
            }
        } ?: PerformancePlayback.END_HOLD
        val interpolation = obj.optNullableString("poseInterpolation")?.let { raw ->
            runCatching { CurveInterpolation.valueOf(raw.trim().uppercase()) }.getOrElse {
                throw IllegalArgumentException("Unsupported rig poseInterpolation mode: '$raw'.")
            }
        } ?: CurveInterpolation.SMOOTH
        return KinetiFrameRigPlacementSpec(
            zIndex = zIndex,
            x = obj.optDouble("x", 0.0).toFloat(),
            y = obj.optDouble("y", 0.0).toFloat(),
            rotationDegrees = obj.optDouble("rotationDegrees", 0.0).toFloat(),
            scaleX = obj.optDouble("scaleX", 1.0).toFloat(),
            scaleY = obj.optDouble("scaleY", 1.0).toFloat(),
            playback = playback,
            poseInterpolation = interpolation,
        )
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotEmpty() }
}

/**
 * Native KinetiFrame actor, revision, performance, and timeline placement adapter built directly
 * against the pinned KinetiFrame APIs (`ActorRepository`, `ActorArtworkStore`,
 * `PerformanceRepository`, `ActorRendering`, and `ActorPlacementReference`).
 */
object KinetiFrameRiggedActorAdapter {
    private val SUPPORTED_IMAGE_MIME_TYPES = setOf("image/png", "image/jpeg", "image/webp")
    private val SUPPORTED_RIG_MIME_TYPES = setOf("application/json", "application/vnd.sflip.rig+json")

    fun isSupportedRigMimeType(mimeType: String): Boolean =
        mimeType.trim().lowercase() in SUPPORTED_RIG_MIME_TYPES

    fun loadAndValidateRigDefinition(
        plan: AnimationProductionPlan,
        subject: AnimationSubjectPlan,
        assetResolver: AnimationAssetResolver,
    ): Pair<KinetiFrameRigDefinition, Map<String, File>> {
        val rigAssetId = subject.rigDefinitionAssetId
            ?: throw IllegalArgumentException("Subject '${subject.id}' has no rigDefinitionAssetId.")
        val assetsById = plan.assets.associateBy { it.id }
        val rigAsset = assetsById[rigAssetId]
            ?: throw IllegalArgumentException("Subject '${subject.id}' references unknown rig definition asset '$rigAssetId'.")
        require(!rigAsset.referenceOnly) {
            "Reference-only asset '$rigAssetId' cannot be used as a production rig definition."
        }
        require(isSupportedRigMimeType(rigAsset.mimeType)) {
            "Rig definition asset '$rigAssetId' must use application/json; found '${rigAsset.mimeType}'."
        }
        val rigFile = assetResolver.resolve(rigAsset)
        require(rigFile.isFile) { "Rig definition file is missing for asset '$rigAssetId'." }
        val definition = KinetiFrameRigDefinitionParser.parse(rigFile.readText(Charsets.UTF_8))

        val artworkFiles = linkedMapOf<String, File>()
        KinetiFrameRigDefinitionParser.referencedArtworkAssetIds(definition).forEach { assetId ->
            val asset = assetsById[assetId]
                ?: throw IllegalArgumentException(
                    "Rig definition '$rigAssetId' references unknown artwork asset '$assetId'.",
                )
            require(!asset.referenceOnly) {
                "Reference-only asset '$assetId' cannot be bound as actor rig artwork."
            }
            val mime = asset.mimeType.trim().lowercase()
            require(mime in SUPPORTED_IMAGE_MIME_TYPES) {
                "Actor rig artwork supports PNG, JPEG and WebP; asset '$assetId' uses '$mime'."
            }
            val file = assetResolver.resolve(asset)
            require(file.isFile) { "Actor rig artwork file is missing for asset '$assetId'." }
            artworkFiles[assetId] = file
        }
        return definition to artworkFiles
    }

    fun createActorAndRevision(
        container: AppContainer,
        subject: AnimationSubjectPlan,
        definition: KinetiFrameRigDefinition,
        artworkFiles: Map<String, File>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): ImportedNativeActor {
        KinetiFrameRigDefinitionParser.validate(definition)
        val suffix = UUID.randomUUID().toString().replace("-", "").take(10)
        val actorId = makeStorageId("actor", "${subject.id}-$suffix")
        val revisionId = makeStorageId("rev", "1-$suffix")
        val displayName = (definition.displayName ?: subject.name).trim().take(60).ifBlank { "Sflip Actor" }

        val (sceneGraph, nativeAssetIdByPlanAssetId) = buildSceneGraph(definition)
        ActorGraphValidation.validate(sceneGraph)
        ActorTemplateContract.validate(definition.templateId, sceneGraph)

        val rigAssets = RigAssetManager()
        val artworkAssetPaths = try {
            loadArtworkBitmaps(nativeAssetIdByPlanAssetId, artworkFiles, rigAssets)
            container.actorArtwork.save(actorId, revisionId, sceneGraph, rigAssets)
        } finally {
            rigAssets.clear()
        }

        val revision = ActorRevision(
            revisionId = revisionId,
            actorId = actorId,
            sceneGraph = sceneGraph,
            artworkAssetPaths = artworkAssetPaths,
            createdAtEpochMs = nowEpochMs,
            view = ActorView.ORIGINAL,
        ).validate()

        val manifest = ActorManifest(
            actorId = actorId,
            displayName = displayName,
            templateId = definition.templateId,
            currentRevisionId = revisionId,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
            viewRevisions = mapOf(ActorView.ORIGINAL to revisionId),
        ).validate()

        val savedManifest = when (val result = container.actors.save(manifest, revision)) {
            is StoreResult.Value -> result.value
            is StoreResult.Failure -> throw IllegalStateException(result.message, result.cause)
        }
        return ImportedNativeActor(
            subjectId = subject.id,
            manifest = savedManifest,
            revision = revision,
            definition = definition,
            usedAssetIds = artworkFiles.keys + listOfNotNull(subject.rigDefinitionAssetId),
        )
    }

    /**
     * Creates and persists a new immutable authored revision for an existing native actor,
     * keeping prior revisions intact so earlier performances remain pinned to their revision.
     */
    fun createActorRevision(
        container: AppContainer,
        actorId: String,
        definition: KinetiFrameRigDefinition,
        artworkFiles: Map<String, File>,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Pair<ActorManifest, ActorRevision> {
        KinetiFrameRigDefinitionParser.validate(definition)
        val suffix = UUID.randomUUID().toString().replace("-", "").take(10)
        val newRevisionId = makeStorageId("rev", suffix)
        val (sceneGraph, nativeAssetIdByPlanAssetId) = buildSceneGraph(definition)
        ActorGraphValidation.validate(sceneGraph)
        ActorTemplateContract.validate(definition.templateId, sceneGraph)

        val rigAssets = RigAssetManager()
        val artworkAssetPaths = try {
            loadArtworkBitmaps(nativeAssetIdByPlanAssetId, artworkFiles, rigAssets)
            container.actorArtwork.save(actorId, newRevisionId, sceneGraph, rigAssets)
        } finally {
            rigAssets.clear()
        }

        return when (
            val result = container.actors.saveRevision(
                actorId = actorId,
                sceneGraph = sceneGraph,
                newRevisionId = newRevisionId,
                nowEpochMs = nowEpochMs,
                artworkAssetPaths = artworkAssetPaths,
                view = ActorView.ORIGINAL,
            )
        ) {
            is StoreResult.Value -> result.value
            is StoreResult.Failure -> throw IllegalStateException(result.message, result.cause)
        }
    }

    fun buildAndSavePerformance(
        container: AppContainer,
        projectId: String,
        plan: AnimationProductionPlan,
        action: AnimationActionPlan,
        actor: ImportedNativeActor,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): PerformanceDocument {
        require(action.method == AnimationMethod.RIGGED || action.method == AnimationMethod.HYBRID) {
            "Action '${action.id}' is not a rigged or hybrid action."
        }
        val durationFrames = action.endFrameExclusive - action.startFrame
        require(durationFrames > 0) { "Action '${action.id}' has non-positive frame duration." }
        val durationMicros = durationFrames.toLong() * 1_000_000L / plan.fps
        require(durationMicros in 1L..PerformanceLimits.MAX_DURATION_MICROS) {
            "Action '${action.id}' duration ($durationMicros us) exceeds KinetiFrame's 2-minute performance limit."
        }

        val graph = actor.revision.sceneGraph
        val rootBoneIds = graph.rootBoneIds.toSet()
        val boneSpecsById = actor.definition.bones.associateBy { it.id }
        val orderedPoses = action.keyPoses.sortedBy { it.frameIndex }

        val poseKeys = mutableListOf<ActorPoseKey>()
        val artworkKeys = mutableListOf<ActorArtworkKey>()
        val rootPointsByBone = linkedMapOf<String, MutableList<RootMotionPoint>>()

        orderedPoses.forEach { pose ->
            val relativeFrame = pose.frameIndex - action.startFrame
            val timeMicros = (relativeFrame.toLong() * 1_000_000L / plan.fps).coerceIn(0L, durationMicros)
            val rotations = linkedMapOf<String, Float>()

            pose.jointTransforms.forEach { (jointId, transform) ->
                val bone = graph.bones[jointId]
                    ?: throw IllegalArgumentException(
                        "Action '${action.id}' references unknown joint ID '$jointId' not present in actor '${actor.manifest.displayName}'.",
                    )
                rotations[jointId] = transform.rotationDegrees
                if (jointId in rootBoneIds && (transform.x != 0f || transform.y != 0f || rootPointsByBone.containsKey(jointId))) {
                    rootPointsByBone.getOrPut(jointId) { mutableListOf() }
                        .add(RootMotionPoint(timeMicros = timeMicros, x = transform.x, y = transform.y))
                } else if (jointId in rootBoneIds && orderedPoses.any { other ->
                        val otherTransform = other.jointTransforms[jointId]
                        otherTransform != null && (otherTransform.x != 0f || otherTransform.y != 0f)
                    }
                ) {
                    rootPointsByBone.getOrPut(jointId) { mutableListOf() }
                        .add(RootMotionPoint(timeMicros = timeMicros, x = transform.x, y = transform.y))
                }
                // Non-root bone translation is not represented as a separate native channel in KinetiFrame's
                // PerformanceDocument (which animates rotations, root motion, contacts, and artwork swaps).
                // Keep validation strict: ensure bone exists and rotation is finite (already validated).
                @Suppress("UNUSED_VARIABLE")
                val ignored = bone
            }

            if (rotations.isNotEmpty()) {
                poseKeys += ActorPoseKey(timeMicros = timeMicros, rotations = rotations)
            }

            val selections = resolveArtworkSelections(
                actionId = action.id,
                expression = pose.expression,
                artworkAssetId = pose.artworkAssetId,
                boneSpecs = boneSpecsById,
            )
            if (selections.isNotEmpty()) {
                artworkKeys += ActorArtworkKey(timeMicros = timeMicros, selections = selections)
            }
        }

        val rootMotionCurves = rootPointsByBone.map { (rootId, points) ->
            RootMotionCurve(
                rootId = rootId,
                points = points.sortedBy { it.timeMicros },
                interpolation = actor.definition.placement.poseInterpolation,
            )
        }

        val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
        val performanceId = makeStorageId("perf", "${action.id}-$suffix")
        val baseName = "${action.actionName} (${action.id})".trim().take(60).ifBlank { "Performance" }

        val document = PerformanceDocument(
            performanceId = performanceId,
            projectId = projectId,
            actorId = actor.manifest.actorId,
            actorRevisionId = actor.revision.revisionId,
            displayName = baseName,
            durationMicros = durationMicros,
            playback = actor.definition.placement.playback,
            poseKeys = poseKeys,
            poseInterpolation = actor.definition.placement.poseInterpolation,
            createdAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
            artworkKeys = artworkKeys,
            rootMotionCurves = rootMotionCurves,
        ).validate()

        return when (val saved = container.performances.save(document)) {
            is StoreResult.Value -> saved.value
            is StoreResult.Failure -> throw IllegalStateException(saved.message, saved.cause)
        }
    }

    fun createAndValidatePlacement(
        container: AppContainer,
        projectDocument: ProjectDocument,
        subject: AnimationSubjectPlan,
        action: AnimationActionPlan,
        actor: ImportedNativeActor,
        performance: PerformanceDocument,
        defaultZIndex: Int,
    ): ActorPlacementReference {
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
        val placementId = makeStorageId("place", "${action.id}-$suffix")
        val label = "${subject.name}: ${action.actionName}".trim().take(60).ifBlank { subject.name.take(60) }
        val durationFrames = action.endFrameExclusive - action.startFrame
        val raw = ActorPlacementReference(
            placementId = placementId,
            performanceId = performance.performanceId,
            actorId = actor.manifest.actorId,
            actorRevisionId = actor.revision.revisionId,
            label = label,
            startFrame = action.startFrame,
            durationFrames = durationFrames,
            repeatCount = 1,
            zIndex = actor.definition.placement.zIndex ?: defaultZIndex,
            transform = actor.definition.placement.toTransform(),
        )
        val prepared = if (raw.transform == Transform()) {
            container.actorRendering.placements.prepare(raw, projectDocument)
        } else {
            verifyPlacementRenderable(container, raw, projectDocument.id, projectDocument.fps)
            raw
        }
        return prepared
    }

    fun verifyPlacementRenderable(
        container: AppContainer,
        placement: ActorPlacementReference,
        projectId: String,
        fps: Int,
        frame: Int = placement.startFrame,
    ) {
        val renderer = container.actorRendering.newRenderer()
        try {
            val resolution = renderer.resolveAll(listOf(placement), projectId, frame, fps).single()
            require(resolution.diagnostic == null) {
                resolution.diagnostic?.message ?: "Native actor placement '${placement.placementId}' failed to resolve."
            }
            val render = requireNotNull(resolution.render) {
                "Native actor placement '${placement.placementId}' produced no render output at frame $frame."
            }
            require(render.commands.isNotEmpty()) {
                "Native actor placement '${placement.placementId}' produced no artwork draw commands at frame $frame."
            }
        } finally {
            renderer.clear()
        }
    }

    fun rollbackActors(container: AppContainer, actorIds: Collection<String>) {
        actorIds.forEach { actorId ->
            runCatching {
                container.actors.archive(actorId) { false }
                container.files.archiveDirectory(actorId).deleteRecursively()
            }
        }
    }

    internal fun buildSceneGraph(definition: KinetiFrameRigDefinition): Pair<SceneGraph, Map<String, String>> {
        val nativeAssetIds = linkedMapOf<String, String>()
        fun nativeAssetIdFor(planAssetId: String): String = nativeAssetIds.getOrPut(planAssetId) {
            makeStorageId("tex", "$planAssetId-${nativeAssetIds.size + 1}")
        }

        val bones = linkedMapOf<String, BoneNode>()
        val rootBoneIds = mutableListOf<String>()

        definition.bones.forEach { spec ->
            if (spec.parentId == null) rootBoneIds += spec.id
            val defaultBinding = spec.artworkAssetId?.takeIf { it.isNotBlank() }?.let { assetId ->
                TextureBinding(
                    assetId = nativeAssetIdFor(assetId),
                    pivot = Point2(spec.pivotX, spec.pivotY),
                    alignment = ArtworkAlignment(
                        offset = Point2(spec.offsetX, spec.offsetY),
                        rotationDegrees = spec.artworkRotationDegrees,
                        scale = spec.artworkScale,
                    ),
                )
            }
            val variants = linkedMapOf<String, ArtworkVariant>()
            spec.variants.forEach { variantSpec ->
                variants[variantSpec.id] = ArtworkVariant(
                    name = variantSpec.name,
                    binding = TextureBinding(
                        assetId = nativeAssetIdFor(variantSpec.artworkAssetId),
                        pivot = Point2(variantSpec.pivotX, variantSpec.pivotY),
                        alignment = ArtworkAlignment(
                            offset = Point2(variantSpec.offsetX, variantSpec.offsetY),
                            rotationDegrees = variantSpec.artworkRotationDegrees,
                            scale = variantSpec.artworkScale,
                        ),
                    ),
                )
            }
            bones[spec.id] = BoneNode(
                hierarchy = BoneHierarchy(id = spec.id, name = spec.name, parentId = spec.parentId),
                rest = BoneRest(
                    length = spec.length,
                    localTransform = Transform(
                        translation = Point2(spec.x, spec.y),
                        rotationDegrees = spec.rotationDegrees,
                        stretch = Point2(spec.scaleX, spec.scaleY),
                    ),
                    ikChainRootId = spec.ikChainRootId,
                ),
                artwork = BoneArtwork(
                    textureSlotId = spec.artworkAssetId,
                    textureBinding = defaultBinding,
                    artworkVariants = variants,
                ),
                display = BoneDisplay(visible = spec.visible, drawOrder = spec.drawOrder),
            )
        }
        return SceneGraph(rootBoneIds = rootBoneIds, bones = bones) to nativeAssetIds
    }

    private fun loadArtworkBitmaps(
        nativeAssetIdByPlanAssetId: Map<String, String>,
        artworkFiles: Map<String, File>,
        rigAssets: RigAssetManager,
    ) {
        nativeAssetIdByPlanAssetId.forEach { (planAssetId, nativeAssetId) ->
            val file = artworkFiles[planAssetId]
                ?: throw IllegalArgumentException("Missing resolved artwork file for rig asset '$planAssetId'.")
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
                ?: throw IllegalArgumentException("Could not decode actor rig artwork asset '$planAssetId'.")
            require(bitmap.width > 0 && bitmap.height > 0) {
                bitmap.recycle()
                "Actor rig artwork asset '$planAssetId' has invalid dimensions."
            }
            rigAssets.registerAsset(nativeAssetId, bitmap)
        }
    }

    private fun resolveArtworkSelections(
        actionId: String,
        expression: String?,
        artworkAssetId: String?,
        boneSpecs: Map<String, KinetiFrameRigBoneSpec>,
    ): Map<String, String> {
        val selections = linkedMapOf<String, String>()

        if (!expression.isNullOrBlank()) {
            val trimmed = expression.trim()
            if (trimmed.equals("default", ignoreCase = true)) {
                boneSpecs.values.filter { it.variants.isNotEmpty() }.forEach { bone ->
                    selections[bone.id] = ""
                }
            } else {
                boneSpecs.values.forEach { bone ->
                    val matched = bone.variants.firstOrNull {
                        it.id.equals(trimmed, ignoreCase = true) || it.name.equals(trimmed, ignoreCase = true)
                    }
                    if (matched != null) {
                        selections[bone.id] = matched.id
                    }
                }
            }
        }

        if (!artworkAssetId.isNullOrBlank()) {
            var matchedAny = false
            boneSpecs.values.forEach { bone ->
                val matchedVariant = bone.variants.firstOrNull { it.artworkAssetId == artworkAssetId }
                if (matchedVariant != null) {
                    selections[bone.id] = matchedVariant.id
                    matchedAny = true
                } else if (bone.artworkAssetId == artworkAssetId) {
                    selections[bone.id] = ""
                    matchedAny = true
                }
            }
            require(matchedAny) {
                "Action '$actionId' key-pose artworkAssetId '$artworkAssetId' does not match any bound bone or variant on the actor rig."
            }
        }

        return selections
    }

    internal fun makeStorageId(prefix: String, raw: String): String {
        val cleaned = raw
            .replace(Regex("[^A-Za-z0-9_-]"), "-")
            .replace(Regex("-+"), "-")
            .trim('-', '_')
            .ifEmpty { "item" }
        val candidate = "$prefix-$cleaned"
        return candidate.take(80).trimEnd('-', '_').ifEmpty { prefix }
    }
}

package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationCameraKeyframePlan
import com.sarim.frameoverlay.model.AnimationSpatialRelationPlan
import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationDrawingJointPlan
import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationAudioClipPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationLayerPlan
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationPlanIssue
import com.sarim.frameoverlay.model.AnimationPlanIssueSeverity
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.AnimationTransform2D
import com.sarim.frameoverlay.model.ColorRole
import org.json.JSONArray
import org.json.JSONObject

data class ProductionPlanSummary(
    val sceneCount: Int,
    val shotCount: Int,
    val subjectCount: Int,
    val layerCount: Int,
    val celCount: Int,
    val readyAssetCelCount: Int,
    val pendingBriefCelCount: Int,
    val heldExposureFrames: Int,
    val audioClipCount: Int,
    val riggedOrHybridActionCount: Int,
    val warnings: List<AnimationPlanIssue>,
    val nativeImportReady: Boolean,
    val nativeImportBlockReason: String?,
)

object AnimationProductionPlanJsonParser {

    fun isProductionPlanJson(jsonText: String): Boolean {
        val trimmed = jsonText.trim()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            val root = JSONObject(trimmed)
            (root.has("schemaVersion") || root.has("planSchemaVersion")) &&
                root.optJSONObject("stage") != null &&
                root.has("totalFrames") &&
                root.optJSONArray("scenes") != null
        }.getOrDefault(false)
    }

    /** Decode syntactically valid JSON without applying production-plan semantic validation. */
    fun decode(jsonText: String): AnimationProductionPlan {
        val root = JSONObject(jsonText.trim())
        val schemaVersion = when {
            root.has("schemaVersion") -> root.getInt("schemaVersion")
            root.has("planSchemaVersion") -> root.getInt("planSchemaVersion")
            else -> throw IllegalArgumentException("Production plan JSON is missing schemaVersion.")
        }
        val id = root.optNullableString("id") ?: root.optNullableString("planId") ?: ""
        val name = root.optNullableString("name") ?: root.optNullableString("projectName") ?: ""
        val fps = if (root.has("fps")) root.getInt("fps") else 0
        val totalFrames = if (root.has("totalFrames")) root.getInt("totalFrames") else 0
        val stageObj = root.optJSONObject("stage")
            ?: throw IllegalArgumentException("Production plan JSON is missing stage dimensions.")
        val stage = AnimationStage(
            widthPx = stageObj.optInt("widthPx", 0),
            heightPx = stageObj.optInt("heightPx", 0),
        )
        val styleProfile = root.optNullableString("styleProfile")

        val scenes = parseArray(root.optJSONArray("scenes")) { obj ->
            AnimationScenePlan(
                id = obj.optString("id", ""),
                title = obj.optString("title", ""),
                startFrame = obj.optInt("startFrame", -1),
                endFrameExclusive = obj.optInt("endFrameExclusive", -1),
                subjectIds = parseStringArray(obj.optJSONArray("subjectIds")),
                spatialRelations = parseArray(obj.optJSONArray("spatialRelations")) { relation ->
                    AnimationSpatialRelationPlan(relation.optString("subjectId", ""), relation.optString("targetId", ""), relation.optString("relation", ""))
                },
            )
        }
        val shots = parseArray(root.optJSONArray("shots")) { obj ->
            AnimationShotPlan(
                id = obj.optString("id", ""),
                sceneId = obj.optString("sceneId", ""),
                startFrame = obj.optInt("startFrame", -1),
                endFrameExclusive = obj.optInt("endFrameExclusive", -1),
                description = obj.optString("description", ""),
                cameraIntent = obj.optNullableString("cameraIntent"),
                cameraKeyframes = parseArray(obj.optJSONArray("cameraKeyframes")) { key ->
                    AnimationCameraKeyframePlan(key.optDouble("progress", Double.NaN).toFloat(), key.optDouble("panX", 0.0).toFloat(), key.optDouble("panY", 0.0).toFloat(), key.optDouble("zoom", 1.0).toFloat())
                },
            )
        }
        val subjects = parseArray(root.optJSONArray("subjects")) { obj ->
            AnimationSubjectPlan(
                id = obj.optString("id", ""),
                name = obj.optString("name", ""),
                kind = obj.optString("kind", ""),
                species = obj.optNullableString("species"),
                visualIdentity = obj.optString("visualIdentity", ""),
                animationMethod = parseMethod(obj.optString("animationMethod", "")),
                rigDefinitionAssetId = obj.optNullableString("rigDefinitionAssetId"),
                approvedModelSheetAssetIds = parseStringArray(obj.optJSONArray("approvedModelSheetAssetIds")),
                continuityLocks = parseStringArray(obj.optJSONArray("continuityLocks")),
                drawingOrder = obj.optInt("drawingOrder", 0),
                layerRole = parseDrawingLayerRole(obj.optString("layerRole", "SUBJECT")),
                drawingBlueprint = parseDrawingBlueprint(obj.optJSONObject("drawingBlueprint")),
            )
        }
        val assets = parseArray(root.optJSONArray("assets")) { obj ->
            val origin = parseOrigin(obj.optString("origin", ""))
            val referenceOnly = if (obj.has("referenceOnly") && !obj.isNull("referenceOnly")) {
                obj.getBoolean("referenceOnly")
            } else {
                origin == AnimationAssetOrigin.REFERENCE
            }
            val incorporated = when {
                obj.has("incorporated") && !obj.isNull("incorporated") -> obj.getBoolean("incorporated")
                obj.has("incorporatedInProject") && !obj.isNull("incorporatedInProject") -> obj.getBoolean("incorporatedInProject")
                else -> false
            }
            AnimationAssetPlan(
                id = obj.optString("id", ""),
                role = obj.optString("role", ""),
                mimeType = obj.optString("mimeType", ""),
                origin = origin,
                relativePath = obj.optNullableString("relativePath"),
                sourceUrl = obj.optNullableString("sourceUrl"),
                author = obj.optNullableString("author"),
                license = obj.optNullableString("license"),
                licenseUrl = obj.optNullableString("licenseUrl"),
                sha256 = obj.optNullableString("sha256"),
                aiDisclosure = obj.optNullableString("aiDisclosure"),
                referenceOnly = referenceOnly,
                incorporated = incorporated,
            )
        }
        val layers = parseArray(root.optJSONArray("layers")) { obj ->
            AnimationLayerPlan(
                id = obj.optString("id", ""),
                name = obj.optString("name", ""),
                order = obj.optInt("order", -1),
                role = obj.optString("role", ""),
                subjectId = obj.optNullableString("subjectId"),
            )
        }
        val cels = parseArray(root.optJSONArray("cels")) { obj ->
            AnimationCelPlan(
                id = obj.optString("id", ""),
                layerId = obj.optString("layerId", ""),
                startFrame = obj.optInt("startFrame", -1),
                endFrameExclusive = obj.optInt("endFrameExclusive", -1),
                subjectId = obj.optNullableString("subjectId"),
                assetId = obj.optNullableString("assetId"),
                artworkBrief = obj.optNullableString("artworkBrief"),
            )
        }
        val actions = parseArray(root.optJSONArray("actions")) { obj ->
            AnimationActionPlan(
                id = obj.optString("id", ""),
                sceneId = obj.optString("sceneId", ""),
                subjectId = obj.optString("subjectId", ""),
                startFrame = obj.optInt("startFrame", -1),
                endFrameExclusive = obj.optInt("endFrameExclusive", -1),
                actionName = obj.optString("actionName", ""),
                motionIntent = obj.optString("motionIntent", ""),
                method = parseMethod(obj.optString("method", "")),
                shotId = obj.optNullableString("shotId"),
                keyPoses = parseArray(obj.optJSONArray("keyPoses")) { poseObj ->
                    AnimationKeyPosePlan(
                        frameIndex = poseObj.optInt("frameIndex", -1),
                        description = poseObj.optString("description", ""),
                        expression = poseObj.optNullableString("expression"),
                        artworkAssetId = poseObj.optNullableString("artworkAssetId"),
                        jointTransforms = parseJointTransforms(poseObj.optJSONObject("jointTransforms")),
                    )
                },
            )
        }
        val audioClips = parseArray(root.optJSONArray("audioClips")) { obj ->
            AnimationAudioClipPlan(
                id = obj.optString("id", ""),
                assetId = obj.optString("assetId", ""),
                startFrame = obj.optInt("startFrame", -1),
                endFrameExclusive = obj.optInt("endFrameExclusive", -1),
                trackIndex = obj.optInt("trackIndex", -1),
                label = obj.optString("label", ""),
            )
        }

        val plan = AnimationProductionPlan(
            schemaVersion = schemaVersion,
            id = id,
            name = name,
            fps = fps,
            stage = stage,
            totalFrames = totalFrames,
            styleProfile = styleProfile,
            scenes = scenes,
            shots = shots,
            subjects = subjects,
            assets = assets,
            layers = layers,
            cels = cels,
            actions = actions,
            audioClips = audioClips,
        )
        return plan
    }

    /** Parse and fail closed unless the decoded plan satisfies the production schema. */
    fun parse(jsonText: String): AnimationProductionPlan {
        val plan = decode(jsonText)
        AnimationProductionPlanValidator.requireValid(plan)
        return plan
    }

    fun toJson(plan: AnimationProductionPlan): JSONObject {
        val root = JSONObject()
            .put("schemaVersion", plan.schemaVersion)
            .put("id", plan.id)
            .put("name", plan.name)
            .put("fps", plan.fps)
            .put("totalFrames", plan.totalFrames)
            .put("styleProfile", plan.styleProfile ?: JSONObject.NULL)
            .put("stage", JSONObject().put("widthPx", plan.stage.widthPx).put("heightPx", plan.stage.heightPx))

        root.put("scenes", JSONArray().apply {
            plan.scenes.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("startFrame", it.startFrame)
                        .put("endFrameExclusive", it.endFrameExclusive)
                        .put("subjectIds", JSONArray(it.subjectIds))
                        .put("spatialRelations", JSONArray().apply { it.spatialRelations.forEach { relation -> put(JSONObject().put("subjectId", relation.subjectId).put("targetId", relation.targetId).put("relation", relation.relation)) } })
                )
            }
        })
        root.put("shots", JSONArray().apply {
            plan.shots.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("sceneId", it.sceneId)
                        .put("startFrame", it.startFrame)
                        .put("endFrameExclusive", it.endFrameExclusive)
                        .put("description", it.description)
                        .put("cameraIntent", it.cameraIntent ?: JSONObject.NULL)
                        .put("cameraKeyframes", JSONArray().apply { it.cameraKeyframes.forEach { key -> put(JSONObject().put("progress", key.progress).put("panX", key.panX).put("panY", key.panY).put("zoom", key.zoom)) } })
                )
            }
        })
        root.put("subjects", JSONArray().apply {
            plan.subjects.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("name", it.name)
                        .put("kind", it.kind)
                        .put("species", it.species ?: JSONObject.NULL)
                        .put("visualIdentity", it.visualIdentity)
                        .put("animationMethod", it.animationMethod.name)
                        .put("rigDefinitionAssetId", it.rigDefinitionAssetId ?: JSONObject.NULL)
                        .put("approvedModelSheetAssetIds", JSONArray(it.approvedModelSheetAssetIds))
                        .put("continuityLocks", JSONArray(it.continuityLocks))
                        .put("drawingOrder", it.drawingOrder)
                        .put("layerRole", it.layerRole.name)
                        .put("drawingBlueprint", drawingBlueprintToJson(it.drawingBlueprint))
                )
            }
        })
        root.put("assets", JSONArray().apply {
            plan.assets.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("role", it.role)
                        .put("mimeType", it.mimeType)
                        .put("origin", it.origin.name)
                        .put("relativePath", it.relativePath ?: JSONObject.NULL)
                        .put("sourceUrl", it.sourceUrl ?: JSONObject.NULL)
                        .put("author", it.author ?: JSONObject.NULL)
                        .put("license", it.license ?: JSONObject.NULL)
                        .put("licenseUrl", it.licenseUrl ?: JSONObject.NULL)
                        .put("sha256", it.sha256 ?: JSONObject.NULL)
                        .put("aiDisclosure", it.aiDisclosure ?: JSONObject.NULL)
                        .put("referenceOnly", it.referenceOnly)
                        .put("incorporated", it.incorporated)
                )
            }
        })
        root.put("layers", JSONArray().apply {
            plan.layers.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("name", it.name)
                        .put("order", it.order)
                        .put("role", it.role)
                        .put("subjectId", it.subjectId ?: JSONObject.NULL)
                )
            }
        })
        root.put("cels", JSONArray().apply {
            plan.cels.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("layerId", it.layerId)
                        .put("startFrame", it.startFrame)
                        .put("endFrameExclusive", it.endFrameExclusive)
                        .put("subjectId", it.subjectId ?: JSONObject.NULL)
                        .put("assetId", it.assetId ?: JSONObject.NULL)
                        .put("artworkBrief", it.artworkBrief ?: JSONObject.NULL)
                )
            }
        })
        root.put("actions", JSONArray().apply {
            plan.actions.forEach { action ->
                val poses = JSONArray().apply {
                    action.keyPoses.forEach { pose ->
                        val transforms = JSONObject()
                        pose.jointTransforms.forEach { (jointId, t) ->
                            transforms.put(
                                jointId,
                                JSONObject()
                                    .put("x", t.x.toDouble())
                                    .put("y", t.y.toDouble())
                                    .put("rotationDegrees", t.rotationDegrees.toDouble())
                                    .put("scaleX", t.scaleX.toDouble())
                                    .put("scaleY", t.scaleY.toDouble())
                            )
                        }
                        put(
                            JSONObject()
                                .put("frameIndex", pose.frameIndex)
                                .put("description", pose.description)
                                .put("expression", pose.expression ?: JSONObject.NULL)
                                .put("artworkAssetId", pose.artworkAssetId ?: JSONObject.NULL)
                                .put("jointTransforms", transforms)
                        )
                    }
                }
                put(
                    JSONObject()
                        .put("id", action.id)
                        .put("sceneId", action.sceneId)
                        .put("shotId", action.shotId ?: JSONObject.NULL)
                        .put("subjectId", action.subjectId)
                        .put("startFrame", action.startFrame)
                        .put("endFrameExclusive", action.endFrameExclusive)
                        .put("actionName", action.actionName)
                        .put("motionIntent", action.motionIntent)
                        .put("method", action.method.name)
                        .put("keyPoses", poses)
                )
            }
        })
        root.put("audioClips", JSONArray().apply {
            plan.audioClips.forEach {
                put(
                    JSONObject()
                        .put("id", it.id)
                        .put("assetId", it.assetId)
                        .put("startFrame", it.startFrame)
                        .put("endFrameExclusive", it.endFrameExclusive)
                        .put("trackIndex", it.trackIndex)
                        .put("label", it.label)
                )
            }
        })
        return root
    }

    fun summarize(plan: AnimationProductionPlan): ProductionPlanSummary {
        val issues = AnimationProductionPlanValidator.validate(plan)
        val warnings = issues.filter { it.severity == AnimationPlanIssueSeverity.WARNING }
        val readiness = runCatching {
            AnimationProductionPlanValidator.requireValid(plan)
            KinetiFrameProductionPlanImporter.validateSupportedFeatures(plan)
        }
        val readyAssetCelCount = plan.cels.count { !it.assetId.isNullOrBlank() }
        return ProductionPlanSummary(
            sceneCount = plan.scenes.size,
            shotCount = plan.shots.size,
            subjectCount = plan.subjects.size,
            layerCount = plan.layers.size,
            celCount = plan.cels.size,
            readyAssetCelCount = readyAssetCelCount,
            pendingBriefCelCount = plan.cels.size - readyAssetCelCount,
            heldExposureFrames = plan.cels.sumOf { (it.endFrameExclusive - it.startFrame - 1).coerceAtLeast(0) },
            audioClipCount = plan.audioClips.size,
            riggedOrHybridActionCount = plan.actions.count { it.method != AnimationMethod.FRAME_BY_FRAME },
            warnings = warnings,
            nativeImportReady = readiness.isSuccess,
            nativeImportBlockReason = readiness.exceptionOrNull()?.message,
        )
    }

    private fun parseDrawingLayerRole(raw: String): AnimationDrawingLayerRole = runCatching {
        AnimationDrawingLayerRole.valueOf(raw.trim().uppercase())
    }.getOrElse { throw IllegalArgumentException("Unsupported drawing layer role: '$raw'.") }

    private fun parseDrawingBlueprint(obj: JSONObject?): AnimationDrawingBlueprint? {
        if (obj == null) return null
        val joints = parseArray(obj.optJSONArray("joints")) { joint ->
            AnimationDrawingJointPlan(joint.optString("id", ""), joint.optNullableString("parentId"),
                joint.optDouble("bindX", Double.NaN).toFloat(), joint.optDouble("bindY", Double.NaN).toFloat())
        }
        val parts = parseArray(obj.optJSONArray("parts")) { part ->
            AnimationDrawingPartPlan(
                id = part.optString("id", ""),
                jointId = part.optNullableString("jointId"),
                points = parseArray(part.optJSONArray("points")) { point -> AnimationDrawingPoint(
                    point.optDouble("x", Double.NaN).toFloat(), point.optDouble("y", Double.NaN).toFloat()) },
                closed = part.optBoolean("closed", true),
                strokeRole = parseColorRole(part.optString("strokeRole", "OUTLINE")),
                fillRole = if (part.has("fillRole") && !part.isNull("fillRole")) parseColorRole(part.optString("fillRole")) else null,
                fillSeed = part.optJSONObject("fillSeed")?.let { seed -> AnimationDrawingPoint(
                    seed.optDouble("x", Double.NaN).toFloat(), seed.optDouble("y", Double.NaN).toFloat()) },
                depthOrder = part.optInt("depthOrder", 0),
                smooth = if (part.has("smooth") && !part.isNull("smooth")) part.getBoolean("smooth") else null,
            )
        }
        return AnimationDrawingBlueprint(
            anchorX = obj.optDouble("anchorX", Double.NaN).toFloat(),
            anchorY = obj.optDouble("anchorY", Double.NaN).toFloat(),
            scaleX = obj.optDouble("scaleX", Double.NaN).toFloat(),
            scaleY = obj.optDouble("scaleY", Double.NaN).toFloat(),
            joints = joints,
            parts = parts,
        )
    }

    private fun drawingBlueprintToJson(blueprint: AnimationDrawingBlueprint?): Any {
        if (blueprint == null) return JSONObject.NULL
        return JSONObject()
            .put("anchorX", blueprint.anchorX.toDouble())
            .put("anchorY", blueprint.anchorY.toDouble())
            .put("scaleX", blueprint.scaleX.toDouble())
            .put("scaleY", blueprint.scaleY.toDouble())
            .put("joints", JSONArray().apply { blueprint.joints.forEach { joint -> put(JSONObject()
                .put("id", joint.id).put("parentId", joint.parentId ?: JSONObject.NULL)
                .put("bindX", joint.bindX.toDouble()).put("bindY", joint.bindY.toDouble())) } })
            .put("parts", JSONArray().apply { blueprint.parts.forEach { part -> put(JSONObject()
                .put("id", part.id).put("jointId", part.jointId ?: JSONObject.NULL)
                .put("points", JSONArray().apply { part.points.forEach { point -> put(JSONObject()
                    .put("x", point.x.toDouble()).put("y", point.y.toDouble())) } })
                .put("closed", part.closed).put("strokeRole", part.strokeRole.name)
                .put("fillRole", part.fillRole?.name ?: JSONObject.NULL)
                .put("fillSeed", part.fillSeed?.let { JSONObject().put("x", it.x.toDouble()).put("y", it.y.toDouble()) } ?: JSONObject.NULL)
                .put("depthOrder", part.depthOrder)
                .apply { if (part.smooth != null) put("smooth", part.smooth) }) } })
    }

    private fun parseColorRole(raw: String): ColorRole = runCatching {
        ColorRole.valueOf(raw.trim().uppercase())
    }.getOrElse { throw IllegalArgumentException("Unsupported drawing color role: '$raw'.") }

    private fun parseMethod(raw: String): AnimationMethod = runCatching {
        AnimationMethod.valueOf(raw.trim().uppercase())
    }.getOrElse {
        throw IllegalArgumentException("Unsupported animationMethod: '$raw'.")
    }

    private fun parseOrigin(raw: String): AnimationAssetOrigin = runCatching {
        AnimationAssetOrigin.valueOf(raw.trim().uppercase())
    }.getOrElse {
        throw IllegalArgumentException("Unsupported asset origin: '$raw'.")
    }

    private fun parseJointTransforms(obj: JSONObject?): Map<String, AnimationTransform2D> {
        if (obj == null) return emptyMap()
        val result = linkedMapOf<String, AnimationTransform2D>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val jointId = keys.next()
            val t = obj.getJSONObject(jointId)
            result[jointId] = AnimationTransform2D(
                x = t.optDouble("x", Double.NaN).toFloat(),
                y = t.optDouble("y", Double.NaN).toFloat(),
                rotationDegrees = t.optDouble("rotationDegrees", 0.0).toFloat(),
                scaleX = t.optDouble("scaleX", 1.0).toFloat(),
                scaleY = t.optDouble("scaleY", 1.0).toFloat(),
            )
        }
        return result
    }

    private fun <T> parseArray(array: JSONArray?, mapper: (JSONObject) -> T): List<T> {
        if (array == null) return emptyList()
        return List(array.length()) { index -> mapper(array.getJSONObject(index)) }
    }

    private fun parseStringArray(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val value = array.optString(i, "").trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
}

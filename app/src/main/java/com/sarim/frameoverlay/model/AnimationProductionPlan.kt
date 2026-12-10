package com.sarim.frameoverlay.model

/**
 * Editor-independent animation intent for Sflip's native KinetiFrame studio.
 * All frame ranges are half-open: [startFrame, endFrameExclusive).
 */
enum class AnimationMethod { FRAME_BY_FRAME, RIGGED, HYBRID }
enum class AnimationDrawingLayerRole { BACKGROUND, SUBJECT, FOREGROUND, EFFECT }
enum class AnimationAssetOrigin { USER_CREATED, AI_GENERATED, IMPORTED, DOWNLOADED, REFERENCE }
enum class AnimationPlanIssueSeverity { ERROR, WARNING }

enum class AnimationSpatialRelation { ON, UNDER, BESIDE, LEFT_OF, RIGHT_OF, ABOVE, BEHIND, IN_FRONT_OF, TOWARD, FROM, INSIDE, WATCHES_FROM }

data class AnimationSpatialRelationPlan(val subjectId: String, val targetId: String, val relation: String)

data class AnimationCameraKeyframePlan(val progress: Float, val panX: Float = 0f, val panY: Float = 0f, val zoom: Float = 1f)

data class AnimationPlanIssue(
    val severity: AnimationPlanIssueSeverity,
    val code: String,
    val message: String,
)

data class AnimationStage(val widthPx: Int, val heightPx: Int)

data class AnimationProductionPlan(
    val schemaVersion: Int = AnimationProductionPlanValidator.CURRENT_SCHEMA_VERSION,
    val id: String,
    val name: String,
    val fps: Int,
    val stage: AnimationStage,
    val totalFrames: Int,
    val styleProfile: String? = null,
    val scenes: List<AnimationScenePlan>,
    val shots: List<AnimationShotPlan> = emptyList(),
    val subjects: List<AnimationSubjectPlan> = emptyList(),
    val assets: List<AnimationAssetPlan> = emptyList(),
    val layers: List<AnimationLayerPlan> = emptyList(),
    val cels: List<AnimationCelPlan> = emptyList(),
    val actions: List<AnimationActionPlan> = emptyList(),
    val audioClips: List<AnimationAudioClipPlan> = emptyList(),
)

data class AnimationScenePlan(
    val id: String,
    val title: String,
    val startFrame: Int,
    val endFrameExclusive: Int,
    /** Every subject visible in this scene, including static props and environment. */
    val subjectIds: List<String> = emptyList(),
    val spatialRelations: List<AnimationSpatialRelationPlan> = emptyList(),
    /** "fade" = this scene fades to black and the next fades in; anything else is a cut. */
    val transitionOut: String = "cut",
)

data class AnimationShotPlan(
    val id: String,
    val sceneId: String,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val description: String,
    val cameraIntent: String? = null,
    val cameraKeyframes: List<AnimationCameraKeyframePlan> = emptyList(),
)

/** kind/species remain open strings; no human-only taxonomy or fixed skeleton is imposed. */
data class AnimationSubjectPlan(
    val id: String,
    val name: String,
    val kind: String,
    val species: String? = null,
    val visualIdentity: String,
    val animationMethod: AnimationMethod,
    val rigDefinitionAssetId: String? = null,
    val approvedModelSheetAssetIds: List<String> = emptyList(),
    val continuityLocks: List<String> = emptyList(),
    val drawingOrder: Int = 0,
    val layerRole: AnimationDrawingLayerRole = AnimationDrawingLayerRole.SUBJECT,
    /** Local vector blueprint; the drawing engine turns it into editable per-frame raster cels. */
    val drawingBlueprint: AnimationDrawingBlueprint? = null,
)

data class AnimationDrawingBlueprint(
    val anchorX: Float,
    val anchorY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val joints: List<AnimationDrawingJointPlan>,
    val parts: List<AnimationDrawingPartPlan>,
)

data class AnimationDrawingJointPlan(
    val id: String,
    val parentId: String? = null,
    val bindX: Float,
    val bindY: Float,
)

data class AnimationDrawingPartPlan(
    val id: String,
    val jointId: String? = null,
    /** Organic contour points in subject-local normalized coordinates (0..1). */
    val points: List<AnimationDrawingPoint>,
    val closed: Boolean = true,
    val strokeRole: ColorRole = ColorRole.OUTLINE,
    val fillRole: ColorRole? = null,
    /** Interior seed used by KinetiFrame's native raster fill importer. */
    val fillSeed: AnimationDrawingPoint? = null,
    val depthOrder: Int = 0,
    /** Explicit smoothing override: false preserves sharp corners on any polygon/polyline; null keeps legacy heuristic. */
    val smooth: Boolean? = null,
)

data class AnimationDrawingPoint(val x: Float, val y: Float)

data class AnimationAssetPlan(
    val id: String,
    val role: String,
    val mimeType: String,
    val origin: AnimationAssetOrigin,
    /** App-private relative path only; never an arbitrary absolute filesystem path. */
    val relativePath: String? = null,
    val sourceUrl: String? = null,
    val author: String? = null,
    val license: String? = null,
    val licenseUrl: String? = null,
    val sha256: String? = null,
    /** Required for AI_GENERATED assets; record "unknown" explicitly when appropriate. */
    val aiDisclosure: String? = null,
    /** References teach construction/motion and are not production artwork by default. */
    val referenceOnly: Boolean = origin == AnimationAssetOrigin.REFERENCE,
    val incorporated: Boolean = false,
)

data class AnimationLayerPlan(
    val id: String,
    val name: String,
    val order: Int,
    val role: String,
    val subjectId: String? = null,
)

data class AnimationCelPlan(
    val id: String,
    val layerId: String,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val subjectId: String? = null,
    val assetId: String? = null,
    /** Valid before generated artwork exists, provided the original-artwork brief is present. */
    val artworkBrief: String? = null,
)

data class AnimationActionPlan(
    val id: String,
    val sceneId: String,
    val subjectId: String,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val actionName: String,
    val motionIntent: String,
    val method: AnimationMethod,
    val shotId: String? = null,
    val keyPoses: List<AnimationKeyPosePlan> = emptyList(),
)

data class AnimationKeyPosePlan(
    val frameIndex: Int,
    val description: String,
    val expression: String? = null,
    val artworkAssetId: String? = null,
    /** Arbitrary stable joint IDs; never assume a fixed 17-point human skeleton. */
    val jointTransforms: Map<String, AnimationTransform2D> = emptyMap(),
)

/** Local-space values interpreted by the selected rig adapter. */
data class AnimationTransform2D(
    val x: Float,
    val y: Float,
    val rotationDegrees: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
)

data class AnimationAudioClipPlan(
    val id: String,
    val assetId: String,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val trackIndex: Int,
    val label: String,
)

enum class AnimationEditorRoute { NATIVE_SFLIP }
enum class AnimationFeature {
    FRAME_BY_FRAME_CELS,
    EXPOSURE_HOLDS,
    RIGGED_ACTORS,
    PERFORMANCE_CURVES,
    MIXED_RIG_AND_DRAWN_SCENES,
    AUDIO_TRACKS,
    SCENE_CHECKPOINTS,
    SEMANTIC_VISUAL_QA,
}
enum class AnimationCapabilityStatus { SUPPORTED, PARTIAL, NOT_IMPLEMENTED, UNKNOWN }

data class AnimationFeatureCapability(
    val feature: AnimationFeature,
    val status: AnimationCapabilityStatus,
    val details: String? = null,
)

/** The native studio adapter reports capability gaps rather than silently dropping plan operations. */
data class AnimationRouteCapabilityReport(
    val route: AnimationEditorRoute,
    val adapterVersion: String,
    val features: List<AnimationFeatureCapability>,
) {
    fun statusOf(feature: AnimationFeature): AnimationCapabilityStatus? =
        features.firstOrNull { it.feature == feature }?.status
}

object AnimationProductionPlanValidator {
    const val CURRENT_SCHEMA_VERSION = 1
    private const val MAX_TOTAL_FRAMES = 1_000_000
    private const val MAX_STAGE_DIMENSION = 8_192
    private val SAFE_ENTITY_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

    fun validate(plan: AnimationProductionPlan): List<AnimationPlanIssue> {
        val issues = mutableListOf<AnimationPlanIssue>()
        fun error(code: String, message: String) {
            issues += AnimationPlanIssue(AnimationPlanIssueSeverity.ERROR, code, message)
        }
        fun warning(code: String, message: String) {
            issues += AnimationPlanIssue(AnimationPlanIssueSeverity.WARNING, code, message)
        }

        if (plan.schemaVersion != CURRENT_SCHEMA_VERSION) error("UNSUPPORTED_SCHEMA", "Unsupported schema version: " + plan.schemaVersion)
        if (plan.id.isBlank()) error("BLANK_PROJECT_ID", "Project ID must not be blank.")
        else if (!SAFE_ENTITY_ID.matches(plan.id)) error("INVALID_PROJECT_ID", "Project ID contains unsupported characters.")
        if (plan.name.isBlank()) error("BLANK_PROJECT_NAME", "Project name must not be blank.")
        if (plan.fps !in 1..60) error("INVALID_FPS", "FPS must be between 1 and 60.")
        if (plan.stage.widthPx !in 1..MAX_STAGE_DIMENSION || plan.stage.heightPx !in 1..MAX_STAGE_DIMENSION) {
            error("INVALID_STAGE", "Stage dimensions must be between 1 and " + MAX_STAGE_DIMENSION + " pixels.")
        }
        if (plan.totalFrames !in 1..MAX_TOTAL_FRAMES) {
            error("INVALID_TOTAL_FRAMES", "Total frames must be between 1 and " + MAX_TOTAL_FRAMES + ".")
        }
        if (plan.scenes.isEmpty()) error("NO_SCENES", "A production plan must contain at least one scene.")

        uniqueIds(plan.scenes.map { it.id }, "scene", issues)
        uniqueIds(plan.shots.map { it.id }, "shot", issues)
        uniqueIds(plan.subjects.map { it.id }, "subject", issues)
        uniqueIds(plan.assets.map { it.id }, "asset", issues)
        uniqueIds(plan.layers.map { it.id }, "layer", issues)
        uniqueIds(plan.cels.map { it.id }, "cel", issues)
        uniqueIds(plan.actions.map { it.id }, "action", issues)
        uniqueIds(plan.audioClips.map { it.id }, "audio clip", issues)

        val scenes = plan.scenes.associateBy { it.id }
        val shots = plan.shots.associateBy { it.id }
        val subjects = plan.subjects.associateBy { it.id }
        val assets = plan.assets.associateBy { it.id }
        val layers = plan.layers.associateBy { it.id }

        plan.scenes.forEach { scene ->
            if (scene.title.isBlank()) error("BLANK_SCENE_TITLE", "Scene " + scene.id + " has no title.")
            validateRange(scene.startFrame, scene.endFrameExclusive, plan.totalFrames, "Scene " + scene.id, issues)
            uniqueIds(scene.subjectIds, "scene subject", issues)
            scene.subjectIds.forEach { subjectId ->
                if (subjectId !in subjects) error("UNKNOWN_SCENE_SUBJECT", "Scene " + scene.id + " references unknown subject " + subjectId + ".")
            }
            scene.spatialRelations.forEach { relation ->
                if (relation.subjectId == relation.targetId) error("SELF_SPATIAL_RELATION", "Scene " + scene.id + " contains a self-referential spatial relation.")
                if (relation.subjectId !in scene.subjectIds) error("UNKNOWN_RELATION_SUBJECT", "Scene " + scene.id + " spatial relation references missing subject " + relation.subjectId + ".")
                if (relation.targetId !in scene.subjectIds) error("UNKNOWN_RELATION_TARGET", "Scene " + scene.id + " spatial relation references missing target " + relation.targetId + ".")
                if (relation.relation !in AnimationSpatialRelation.values().map { it.name }) error("UNKNOWN_SPATIAL_RELATION", "Scene " + scene.id + " has unsupported spatial relation " + relation.relation + ".")
            }
        }

        plan.shots.forEach { shot ->
            val scene = scenes[shot.sceneId]
            if (scene == null) error("UNKNOWN_SHOT_SCENE", "Shot " + shot.id + " references an unknown scene.")
            if (shot.description.isBlank()) error("BLANK_SHOT_DESCRIPTION", "Shot " + shot.id + " has no description.")
            validateRange(shot.startFrame, shot.endFrameExclusive, plan.totalFrames, "Shot " + shot.id, issues)
            if (scene != null && (shot.startFrame < scene.startFrame || shot.endFrameExclusive > scene.endFrameExclusive)) {
                error("SHOT_OUTSIDE_SCENE", "Shot " + shot.id + " must fit inside scene " + scene.id + ".")
            }
            val cameraKeys = shot.cameraKeyframes
            if (cameraKeys.isNotEmpty()) {
                if (cameraKeys.size !in 2..16) error("INVALID_CAMERA_KEYFRAME_COUNT", "Shot " + shot.id + " needs 2..16 camera keyframes.")
                if (kotlin.math.abs(cameraKeys.first().progress) > 0.0001f || kotlin.math.abs(cameraKeys.last().progress - 1f) > 0.0001f) error("CAMERA_KEYFRAME_RANGE", "Shot " + shot.id + " camera keyframes must cover progress 0 through 1.")
                if (!cameraKeys.zipWithNext().all { (a, b) -> b.progress > a.progress }) error("CAMERA_KEYFRAME_ORDER", "Shot " + shot.id + " camera keyframes must be strictly increasing.")
                cameraKeys.forEach { key ->
                    if (!key.progress.isFinite() || key.progress !in 0f..1f || !key.panX.isFinite() || key.panX !in -0.4f..0.4f || !key.panY.isFinite() || key.panY !in -0.4f..0.4f || !key.zoom.isFinite() || key.zoom !in 0.6f..2f) error("INVALID_CAMERA_KEYFRAME", "Shot " + shot.id + " contains an invalid camera keyframe.")
                }
            }
        }

        plan.subjects.forEach { subject ->
            if (subject.name.isBlank()) error("BLANK_SUBJECT_NAME", "Subject " + subject.id + " has no name.")
            if (subject.kind.isBlank()) error("BLANK_SUBJECT_KIND", "Subject " + subject.id + " has no kind.")
            if (subject.visualIdentity.isBlank()) error("MISSING_VISUAL_IDENTITY", "Subject " + subject.id + " needs an approved visual identity.")
            subject.drawingBlueprint?.let { validateDrawingBlueprint(subject.id, it, issues) }
            subject.approvedModelSheetAssetIds.forEach { assetId ->
                if (assetId !in assets) error("UNKNOWN_MODEL_SHEET_ASSET", "Subject " + subject.id + " references unknown model-sheet asset " + assetId + ".")
            }
            subject.rigDefinitionAssetId?.let { assetId ->
                val rigAsset = assets[assetId]
                if (rigAsset == null) error("UNKNOWN_RIG_DEFINITION_ASSET", "Subject " + subject.id + " references unknown rig definition asset " + assetId + ".")
                else if (rigAsset.referenceOnly) error("REFERENCE_USED_AS_RIG_DEFINITION", "Reference-only asset " + assetId + " cannot be used as a production rig definition.")
            }
            val requiresRig = subject.animationMethod == AnimationMethod.RIGGED ||
                plan.actions.any { it.subjectId == subject.id && (it.method == AnimationMethod.RIGGED || it.method == AnimationMethod.HYBRID) }
            if (requiresRig && subject.rigDefinitionAssetId.isNullOrBlank()) {
                error("RIG_DEFINITION_MISSING", "Rigged subject " + subject.id + " needs a production rig definition asset.")
            }
        }

        plan.assets.forEach { asset ->
            if (asset.role.isBlank()) error("BLANK_ASSET_ROLE", "Asset " + asset.id + " has no role.")
            if (asset.mimeType.isBlank()) error("BLANK_ASSET_MIME", "Asset " + asset.id + " has no MIME type.")
            asset.relativePath?.let {
                if (!isSafeRelativePath(it)) error("UNSAFE_ASSET_PATH", "Asset " + asset.id + " has an unsafe relative path.")
            }
            asset.sourceUrl?.let {
                if (!isHttpUrl(it)) error("INVALID_ASSET_SOURCE_URL", "Asset " + asset.id + " source URL must use HTTP or HTTPS.")
            }
            asset.licenseUrl?.let {
                if (!isHttpUrl(it)) error("INVALID_LICENSE_URL", "Asset " + asset.id + " license URL must use HTTP or HTTPS.")
            }
            asset.sha256?.let {
                if (!it.matches(Regex("^[0-9a-fA-F]{64}$"))) {
                    error("INVALID_ASSET_SHA256", "Asset " + asset.id + " SHA-256 must contain 64 hexadecimal characters.")
                }
            }
            if (asset.origin == AnimationAssetOrigin.DOWNLOADED && asset.sourceUrl.isNullOrBlank()) {
                error("DOWNLOADED_ASSET_WITHOUT_SOURCE", "Downloaded asset " + asset.id + " must retain its source URL.")
            }
            if (asset.origin == AnimationAssetOrigin.AI_GENERATED && asset.aiDisclosure.isNullOrBlank()) {
                error("AI_DISCLOSURE_MISSING", "AI-generated asset " + asset.id + " must disclose its generation process.")
            }
            if (asset.origin == AnimationAssetOrigin.REFERENCE && !asset.referenceOnly) {
                error("REFERENCE_NOT_MARKED_REFERENCE_ONLY", "Reference asset " + asset.id + " must be reference-only by default.")
            }
            if (asset.referenceOnly && asset.incorporated) {
                error("REFERENCE_INCORPORATED", "Reference-only asset " + asset.id + " cannot be marked as incorporated artwork.")
            }
            if (asset.origin == AnimationAssetOrigin.DOWNLOADED ||
                asset.origin == AnimationAssetOrigin.IMPORTED ||
                asset.origin == AnimationAssetOrigin.REFERENCE
            ) {
                if (asset.license.isNullOrBlank()) warning("ASSET_LICENSE_UNKNOWN", "Asset " + asset.id + " has no recorded license; review reuse rights.")
                if (asset.sha256.isNullOrBlank()) warning("ASSET_CHECKSUM_MISSING", "Asset " + asset.id + " has no recorded checksum.")
                if (asset.sourceUrl.isNullOrBlank() && asset.author.isNullOrBlank()) {
                    warning("ASSET_PROVENANCE_INCOMPLETE", "Asset " + asset.id + " has neither a source URL nor an author.")
                }
            }
        }

        val layerOrders = mutableSetOf<Int>()
        plan.layers.forEach { layer ->
            if (layer.name.isBlank()) error("BLANK_LAYER_NAME", "Layer " + layer.id + " has no name.")
            if (layer.role.isBlank()) error("BLANK_LAYER_ROLE", "Layer " + layer.id + " has no role.")
            if (layer.order < 0) error("NEGATIVE_LAYER_ORDER", "Layer " + layer.id + " has a negative order.")
            if (!layerOrders.add(layer.order)) error("DUPLICATE_LAYER_ORDER", "Layer order " + layer.order + " is used more than once.")
            layer.subjectId?.let {
                if (it !in subjects) error("UNKNOWN_LAYER_SUBJECT", "Layer " + layer.id + " references unknown subject " + it + ".")
            }
        }

        plan.cels.forEach { cel ->
            if (cel.layerId !in layers) error("UNKNOWN_CEL_LAYER", "Cel " + cel.id + " references unknown layer " + cel.layerId + ".")
            cel.subjectId?.let {
                if (it !in subjects) error("UNKNOWN_CEL_SUBJECT", "Cel " + cel.id + " references unknown subject " + it + ".")
            }
            validateRange(cel.startFrame, cel.endFrameExclusive, plan.totalFrames, "Cel " + cel.id, issues)
            if (cel.assetId == null && cel.artworkBrief.isNullOrBlank()) {
                error("CEL_WITHOUT_ARTWORK", "Cel " + cel.id + " needs an artwork asset or an original-artwork brief.")
            }
            cel.assetId?.let { assetId ->
                val asset = assets[assetId]
                if (asset == null) error("UNKNOWN_CEL_ASSET", "Cel " + cel.id + " references unknown asset " + assetId + ".")
                else if (asset.referenceOnly) error("REFERENCE_USED_AS_CEL", "Reference-only asset " + assetId + " cannot be production artwork.")
            }
        }

        plan.cels.groupBy { it.layerId }.forEach { (layerId, layerCels) ->
            val ordered = layerCels.sortedBy { it.startFrame }
            ordered.zipWithNext().forEach { (previous, next) ->
                if (next.startFrame < previous.endFrameExclusive) {
                    error("OVERLAPPING_LAYER_CELS", "Cels " + previous.id + " and " + next.id + " overlap on layer " + layerId + ".")
                }
            }
        }

        plan.actions.forEach { action ->
            val scene = scenes[action.sceneId]
            val subject = subjects[action.subjectId]
            if (scene == null) error("UNKNOWN_ACTION_SCENE", "Action " + action.id + " references unknown scene.")
            if (subject == null) error("UNKNOWN_ACTION_SUBJECT", "Action " + action.id + " references unknown subject.")
            if (scene != null && scene.subjectIds.isNotEmpty() && action.subjectId !in scene.subjectIds) {
                error("ACTION_SUBJECT_NOT_IN_SCENE", "Action " + action.id + " animates subject " + action.subjectId + " which is not listed in scene " + scene.id + ".")
            }
            if (action.actionName.isBlank()) error("BLANK_ACTION_NAME", "Action " + action.id + " has no action name.")
            if (action.motionIntent.isBlank()) error("BLANK_MOTION_INTENT", "Action " + action.id + " has no motion intent.")
            validateRange(action.startFrame, action.endFrameExclusive, plan.totalFrames, "Action " + action.id, issues)
            if (scene != null && (action.startFrame < scene.startFrame || action.endFrameExclusive > scene.endFrameExclusive)) {
                error("ACTION_OUTSIDE_SCENE", "Action " + action.id + " must fit inside scene " + scene.id + ".")
            }
            action.shotId?.let { shotId ->
                val shot = shots[shotId]
                if (shot == null) error("UNKNOWN_ACTION_SHOT", "Action " + action.id + " references unknown shot " + shotId + ".")
                else if (shot.sceneId != action.sceneId || action.startFrame < shot.startFrame || action.endFrameExclusive > shot.endFrameExclusive) {
                    error("ACTION_OUTSIDE_SHOT", "Action " + action.id + " must fit inside its referenced shot.")
                }
            }
            if (subject != null && subject.animationMethod != AnimationMethod.HYBRID && action.method != subject.animationMethod) {
                error("SUBJECT_METHOD_MISMATCH", "Action " + action.id + " method does not match subject " + subject.id + ".")
            }

            val poseFrames = mutableSetOf<Int>()
            action.keyPoses.forEach { pose ->
                if (!poseFrames.add(pose.frameIndex)) error("DUPLICATE_KEY_POSE_FRAME", "Action " + action.id + " repeats key-pose frame " + pose.frameIndex + ".")
                if (pose.frameIndex < action.startFrame || pose.frameIndex >= action.endFrameExclusive) {
                    error("KEY_POSE_OUTSIDE_ACTION", "Key pose must be inside action " + action.id + ".")
                }
                if (pose.description.isBlank()) error("BLANK_KEY_POSE_DESCRIPTION", "Action " + action.id + " has an undescribed key pose.")
                pose.artworkAssetId?.let { assetId ->
                    val asset = assets[assetId]
                    if (asset == null) error("UNKNOWN_KEY_POSE_ASSET", "Action " + action.id + " references unknown key-pose asset " + assetId + ".")
                    else if (asset.referenceOnly) error("REFERENCE_USED_AS_KEY_POSE", "Reference-only asset " + assetId + " cannot be key-pose artwork.")
                }
                pose.jointTransforms.forEach { (jointId, transform) ->
                    if (jointId.isBlank()) error("BLANK_JOINT_ID", "Action " + action.id + " contains a blank joint ID.")
                    if (!transform.isFinite()) error("INVALID_JOINT_TRANSFORM", "Action " + action.id + " has a non-finite transform.")
                    else if (transform.scaleX == 0f || transform.scaleY == 0f) error("ZERO_JOINT_SCALE", "Action " + action.id + " has a zero joint scale.")
                    if (subject?.drawingBlueprint != null && subject.drawingBlueprint.joints.none { it.id == jointId }) {
                        error("UNKNOWN_DRAWING_JOINT", "Action " + action.id + " references unknown drawing joint " + jointId + " on subject " + subject.id + ".")
                    }
                }
            }
            if (action.method == AnimationMethod.RIGGED && action.keyPoses.isNotEmpty() &&
                action.keyPoses.all { it.jointTransforms.isEmpty() }
            ) {
                warning("RIGGED_ACTION_WITHOUT_JOINT_KEYS", "Rigged action " + action.id + " needs a verified motion preset or generated rig track.")
            }
            if (action.method == AnimationMethod.FRAME_BY_FRAME && action.keyPoses.isNotEmpty() &&
                action.keyPoses.all { it.artworkAssetId.isNullOrBlank() }
            ) {
                warning("DRAWN_ACTION_WITHOUT_KEY_ARTWORK", "Frame-by-frame action " + action.id + " has no artwork assets on its key poses yet.")
            }
        }

        plan.audioClips.forEach { clip ->
            if (clip.label.isBlank()) error("BLANK_AUDIO_LABEL", "Audio clip " + clip.id + " has no label.")
            if (clip.trackIndex < 0) error("NEGATIVE_AUDIO_TRACK", "Audio clip " + clip.id + " has a negative track index.")
            validateRange(clip.startFrame, clip.endFrameExclusive, plan.totalFrames, "Audio clip " + clip.id, issues)
            val asset = assets[clip.assetId]
            if (asset == null) error("UNKNOWN_AUDIO_ASSET", "Audio clip " + clip.id + " references unknown asset " + clip.assetId + ".")
            else {
                if (asset.referenceOnly) error("REFERENCE_USED_AS_AUDIO", "Reference-only asset " + clip.assetId + " cannot be used as audio.")
                if (!asset.mimeType.startsWith("audio/", ignoreCase = true)) {
                    error("AUDIO_ASSET_MIME_MISMATCH", "Audio clip " + clip.id + " must reference an audio MIME type.")
                }
            }
        }

        return issues
    }

    fun requireValid(plan: AnimationProductionPlan) {
        val errors = validate(plan).filter { it.severity == AnimationPlanIssueSeverity.ERROR }
        require(errors.isEmpty()) {
            "Animation production plan is invalid: " + errors.joinToString("; ") { it.code + ": " + it.message }
        }
    }

    private fun validateDrawingBlueprint(
        subjectId: String,
        blueprint: AnimationDrawingBlueprint,
        issues: MutableList<AnimationPlanIssue>,
    ) {
        fun error(code: String, message: String) {
            issues += AnimationPlanIssue(AnimationPlanIssueSeverity.ERROR, code, message)
        }
        if (!blueprint.anchorX.isFinite() || blueprint.anchorX !in 0f..1f ||
            !blueprint.anchorY.isFinite() || blueprint.anchorY !in 0f..1f
        ) error("INVALID_DRAWING_ANCHOR", "Subject " + subjectId + " drawing anchor must be normalized.")
        if (!blueprint.scaleX.isFinite() || blueprint.scaleX !in 0.02f..1.5f ||
            !blueprint.scaleY.isFinite() || blueprint.scaleY !in 0.02f..1.5f
        ) error("INVALID_DRAWING_SCALE", "Subject " + subjectId + " drawing scale must be finite and within 0.02..1.5.")
        if (blueprint.joints.isEmpty() || blueprint.joints.size > 32) error("INVALID_DRAWING_JOINT_COUNT", "Subject " + subjectId + " needs 1..32 drawing joints.")
        if (blueprint.parts.isEmpty() || blueprint.parts.size > 64) error("INVALID_DRAWING_PART_COUNT", "Subject " + subjectId + " needs 1..64 drawing parts.")
        uniqueIds(blueprint.joints.map { it.id }, "drawing joint", issues)
        uniqueIds(blueprint.parts.map { it.id }, "drawing part", issues)
        val joints = blueprint.joints.associateBy { it.id }
        if (blueprint.joints.count { it.parentId == null } != 1) error("DRAWING_ROOT_JOINT_COUNT", "Subject " + subjectId + " must have exactly one root drawing joint.")
        if (blueprint.joints.none { it.id == "root" && it.parentId == null }) error("MISSING_DRAWING_ROOT", "Subject " + subjectId + " must name its root drawing joint 'root'.")
        blueprint.joints.forEach { joint ->
            if (!joint.bindX.isFinite() || joint.bindX !in 0f..1f || !joint.bindY.isFinite() || joint.bindY !in 0f..1f) {
                error("INVALID_DRAWING_JOINT_BIND", "Subject " + subjectId + " joint " + joint.id + " has an invalid bind point.")
            }
            if (joint.parentId != null && joint.parentId !in joints) error("UNKNOWN_DRAWING_JOINT_PARENT", "Subject " + subjectId + " joint " + joint.id + " references unknown parent " + joint.parentId + ".")
            val visited = mutableSetOf<String>()
            var current: AnimationDrawingJointPlan? = joint
            while (current != null) {
                if (!visited.add(current.id)) {
                    error("DRAWING_JOINT_CYCLE", "Subject " + subjectId + " drawing joints contain a parent cycle.")
                    break
                }
                current = current.parentId?.let { joints[it] }
            }
        }
        blueprint.parts.forEach { part ->
            if (part.jointId != null && part.jointId !in joints) error("UNKNOWN_DRAWING_PART_JOINT", "Subject " + subjectId + " part " + part.id + " references unknown joint " + part.jointId + ".")
            val minimum = if (part.closed) 4 else 2
            if (part.points.size !in minimum..64) error("INVALID_DRAWING_PART_POINTS", "Subject " + subjectId + " part " + part.id + " needs " + minimum + "..64 points.")
            part.points.forEach { point ->
                if (!point.x.isFinite() || point.x !in 0f..1f || !point.y.isFinite() || point.y !in 0f..1f) error("INVALID_DRAWING_POINT", "Subject " + subjectId + " part " + part.id + " has a point outside normalized local coordinates.")
            }
            if (part.fillRole != null && (!part.closed || part.fillSeed == null)) error("DRAWING_FILL_SEED_MISSING", "Subject " + subjectId + " part " + part.id + " needs a closed contour and fill seed.")
            part.fillSeed?.let { seed ->
                if (!seed.x.isFinite() || seed.x !in 0f..1f || !seed.y.isFinite() || seed.y !in 0f..1f) error("INVALID_DRAWING_FILL_SEED", "Subject " + subjectId + " part " + part.id + " has an invalid fill seed.")
            }
        }
    }

    private fun uniqueIds(ids: List<String>, entityName: String, issues: MutableList<AnimationPlanIssue>) {
        val seen = mutableSetOf<String>()
        ids.forEachIndexed { index, id ->
            val label = entityName.replaceFirstChar { it.uppercase() }
            when {
                id.isBlank() -> issues += AnimationPlanIssue(
                    AnimationPlanIssueSeverity.ERROR,
                    "BLANK_" + entityName.uppercase().replace(' ', '_') + "_ID",
                    label + " at index " + index + " has a blank ID.",
                )
                !SAFE_ENTITY_ID.matches(id) -> issues += AnimationPlanIssue(
                    AnimationPlanIssueSeverity.ERROR,
                    "INVALID_ENTITY_ID",
                    label + " ID contains unsupported characters.",
                )
                !seen.add(id) -> issues += AnimationPlanIssue(
                    AnimationPlanIssueSeverity.ERROR,
                    "DUPLICATE_" + entityName.uppercase().replace(' ', '_') + "_ID",
                    label + " ID " + id + " is duplicated.",
                )
            }
        }
    }

    private fun validateRange(
        startFrame: Int,
        endFrameExclusive: Int,
        totalFrames: Int,
        label: String,
        issues: MutableList<AnimationPlanIssue>,
    ) {
        if (startFrame < 0 || endFrameExclusive <= startFrame || endFrameExclusive > totalFrames) {
            issues += AnimationPlanIssue(
                AnimationPlanIssueSeverity.ERROR,
                "INVALID_FRAME_RANGE",
                label + " must use a non-empty half-open range within 0 until " + totalFrames + ".",
            )
        }
    }

    private fun isHttpUrl(value: String): Boolean =
        (value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)) &&
            value.substringAfter("://").isNotBlank() && value.none { it.isWhitespace() }

    private fun isSafeRelativePath(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        return normalized.isNotBlank() && !normalized.startsWith('/') &&
            !Regex("^[A-Za-z]:").containsMatchIn(normalized) &&
            normalized.split('/').none { it.isBlank() || it == "." || it == ".." }
    }
}

private fun AnimationTransform2D.isFinite(): Boolean =
    x.isFinite() && y.isFinite() && rotationDegrees.isFinite() &&
        scaleX.isFinite() && scaleY.isFinite()

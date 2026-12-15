package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationCameraKeyframePlan
import com.sarim.frameoverlay.model.AnimationSpatialRelationPlan
import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationDrawingJointPlan
import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationScenePlan
import com.sarim.frameoverlay.model.AnimationShotPlan
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.ColorRole
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Compact semantic description emitted by the local model.
 *
 * The model describes story structure, subject identity, construction intent and motion beats.
 * Deterministic Kotlin registries construct geometry and sample frame-by-frame motion.
 */
data class AnimationSceneCard(
    val schemaVersion: Int,
    val title: String,
    val scenes: List<AnimationSceneCardScene>,
    val unsupportedSubjects: List<String> = emptyList(),
)

data class AnimationSceneCardScene(
    val title: String,
    val description: String,
    val durationSeconds: Float,
    val background: AnimationSceneCardBackground,
    val subjects: List<AnimationSceneCardSubject>,
    val cameraIntent: String? = null,
    val transitionOut: SceneTransitionKind = SceneTransitionKind.CUT,
    val attachments: List<AttachmentConstraint> = emptyList(),
    val cameraKeyframes: List<CameraShotKeyframe> = emptyList(),
    val relations: List<SceneGraphRelation> = emptyList(),
)

data class AnimationSceneCardBackground(
    val skyColor: ColorRole,
    val groundColor: ColorRole?,
    val groundY: Float,
)

/**
 * All shapes backed by real deterministic Kotlin constructors in [SubjectConstructorRegistry].
 * Unknown names remain strictly rejected rather than silently downgraded to placeholder art.
 */
enum class AnimationSceneCardShape {
    // Primitives
    CIRCLE,
    RECTANGLE,
    ROUNDED_RECTANGLE,
    TRIANGLE,
    ELLIPSE,
    LINE,
    CURVE,
    ARC,
    PATH,
    POLYGON,
    // Stylized simple semantic constructors
    BALL,
    BOX,
    HUMAN,
    ANIMAL,
    TREE,
    VEHICLE,
    FURNITURE,
    ENVIRONMENT_OBJECT,
    // Compositional builder for novel concepts assembled from primitive components
    COMPOSITE,
}

/** Optional structured action beat inside a subject's sequential timeline within a scene. */
data class AnimationSceneCardAction(
    val action: String,
    val startProgress: Float,
    val endProgress: Float,
    val fromX: Float? = null,
    val fromY: Float? = null,
    val toX: Float? = null,
    val toY: Float? = null,
    val direction: String? = null,
    val easing: String? = null,
    val speed: Float? = null,
    val rotationDegrees: Float? = null,
    val scaleX: Float? = null,
    val scaleY: Float? = null,
    val bounceCount: Int? = null,
    val jumpHeight: Float? = null,
    val holdAtEnd: Boolean = false,
    val waypoints: List<AnimationDrawingPoint> = emptyList(),
    /** Words this action speaks aloud (quoted speech); the mouth shapes follow them. */
    val speech: String? = null,
)

data class AnimationSceneCardSubject(
    val id: String,
    val name: String,
    val description: String,
    val shape: AnimationSceneCardShape,
    val color: ColorRole,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val motionName: String,
    val motionIntent: String,
    val keyframes: List<AnimationSceneCardKeyframe>,
    val sides: Int? = null,
    val cornerRadius: Float? = null,
    val customPoints: List<AnimationDrawingPoint> = emptyList(),
    val easing: String? = null,
    val direction: String? = null,
    val holdAtEnd: Boolean? = null,
    val actions: List<AnimationSceneCardAction> = emptyList(),
    val styleHint: String? = null,
    val depthPlane: String? = null,
    val bounceCount: Int? = null,
    val components: List<SubjectComponentSpec> = emptyList(),
    val approximationNote: String? = null,
    val expression: String? = null,
    val facingLeft: Boolean = false,
    val morphTargetShape: AnimationSceneCardShape? = null,
)

data class AnimationSceneCardKeyframe(
    val progress: Float,
    val x: Float,
    val y: Float,
    val rotationDegrees: Float,
    val scaleX: Float,
    val scaleY: Float,
)

/** Captures both the reconciled scene card and human-readable diagnostic repair notes. */
data class SceneCardNormalizationResult(
    val card: AnimationSceneCard,
    val repairs: List<String>,
)

/**
 * Strict parser for the compact model-facing scene-card contract.
 * Accepts unambiguous color and shape aliases that map to real constructors/palette roles,
 * while strictly rejecting unknown shapes and colors rather than inventing placeholder art.
 */
object AnimationSceneCardParser {
    private const val SCHEMA_VERSION = 1
    private val SAFE_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

    private val shapeAliases: Map<String, AnimationSceneCardShape> = mapOf(
        "RECT" to AnimationSceneCardShape.RECTANGLE,
        "SQUARE" to AnimationSceneCardShape.RECTANGLE,
        "ROUNDED_RECT" to AnimationSceneCardShape.ROUNDED_RECTANGLE,
        "ROUND_RECT" to AnimationSceneCardShape.ROUNDED_RECTANGLE,
        "ROUND_RECTANGLE" to AnimationSceneCardShape.ROUNDED_RECTANGLE,
        "CAPSULE" to AnimationSceneCardShape.ROUNDED_RECTANGLE,
        "OVAL" to AnimationSceneCardShape.ELLIPSE,
        "SEGMENT" to AnimationSceneCardShape.LINE,
        "POLY" to AnimationSceneCardShape.POLYGON,
        "PENTAGON" to AnimationSceneCardShape.POLYGON,
        "HEXAGON" to AnimationSceneCardShape.POLYGON,
        "OCTAGON" to AnimationSceneCardShape.POLYGON,
        "DIAMOND" to AnimationSceneCardShape.POLYGON,
        "STAR" to AnimationSceneCardShape.POLYGON,
        "SPHERE" to AnimationSceneCardShape.BALL,
        "ORB" to AnimationSceneCardShape.BALL,
        "CRATE" to AnimationSceneCardShape.BOX,
        "CUBE" to AnimationSceneCardShape.BOX,
        "PACKAGE" to AnimationSceneCardShape.BOX,
        "BLOCK" to AnimationSceneCardShape.BOX,
        "CAT" to AnimationSceneCardShape.ANIMAL,
        "DOG" to AnimationSceneCardShape.ANIMAL,
        "BIRD" to AnimationSceneCardShape.ANIMAL,
        "FISH" to AnimationSceneCardShape.ANIMAL,
        "RABBIT" to AnimationSceneCardShape.ANIMAL,
        "HORSE" to AnimationSceneCardShape.ANIMAL,
        "FOX" to AnimationSceneCardShape.ANIMAL,
        "BUTTERFLY" to AnimationSceneCardShape.ANIMAL,
        "MOTH" to AnimationSceneCardShape.ANIMAL,
        "CAR" to AnimationSceneCardShape.VEHICLE,
        "TRUCK" to AnimationSceneCardShape.VEHICLE,
        "BUS" to AnimationSceneCardShape.VEHICLE,
        "VAN" to AnimationSceneCardShape.VEHICLE,
        "ROCKET" to AnimationSceneCardShape.VEHICLE,
        "CHAIR" to AnimationSceneCardShape.FURNITURE,
        "TABLE" to AnimationSceneCardShape.FURNITURE,
        "DESK" to AnimationSceneCardShape.FURNITURE,
        "BENCH" to AnimationSceneCardShape.FURNITURE,
        "SOFA" to AnimationSceneCardShape.FURNITURE,
        "COUCH" to AnimationSceneCardShape.FURNITURE,
        "CLOUD" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "SUN" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "MOON" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "ROCK" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "BOULDER" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "MOUNTAIN" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "HILL" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "HOUSE" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "BUILDING" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "ROOF" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "DOOR" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "WINDOW" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "ROAD" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "FLOWER" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "LEAF" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "RAIN" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "WATER" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "POND" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "RIVER" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "BRANCH" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "STONE" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "SPARK" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "PARTICLE" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
        "ENV_OBJECT" to AnimationSceneCardShape.ENVIRONMENT_OBJECT,
    )

    private val colorAliases: Map<String, ColorRole> = mapOf(
        "BLUE" to ColorRole.WATER,
        "COBALT" to ColorRole.WATER,
        "AZURE" to ColorRole.WATER,
        "ROYAL_BLUE" to ColorRole.WATER,
        "NAVY" to ColorRole.FABRIC,
        "DARK_BLUE" to ColorRole.FABRIC,
        "INDIGO" to ColorRole.FABRIC,
        "SKY" to ColorRole.SKY_BG,
        "SKY_BLUE" to ColorRole.SKY_BG,
        "LIGHT_BLUE" to ColorRole.SKY_BG,
        "CYAN" to ColorRole.SKY_BG,
        "CRIMSON" to ColorRole.RED,
        "SCARLET" to ColorRole.RED,
        "MAROON" to ColorRole.RED,
        "GREY" to ColorRole.STONE,
        "GRAY" to ColorRole.STONE,
        "SLATE" to ColorRole.STONE,
        "CONCRETE" to ColorRole.STONE,
        "SILVER" to ColorRole.METAL,
        "STEEL" to ColorRole.METAL,
        "LIGHT_GREY" to ColorRole.METAL,
        "LIGHT_GRAY" to ColorRole.METAL,
        "GREEN" to ColorRole.FOLIAGE,
        "FOREST_GREEN" to ColorRole.FOLIAGE,
        "DARK_GREEN" to ColorRole.FOLIAGE,
        "GRASS" to ColorRole.GROUND_PROP,
        "GRASS_GREEN" to ColorRole.GROUND_PROP,
        "LIGHT_GREEN" to ColorRole.GROUND_PROP,
        "OLIVE" to ColorRole.GROUND_PROP,
        "BROWN" to ColorRole.WOOD,
        "TAN" to ColorRole.WOOD,
        "OAK" to ColorRole.WOOD,
        "CARDBOARD" to ColorRole.WOOD,
        "DARK_BROWN" to ColorRole.HAIR,
        "YELLOW" to ColorRole.ACCENT,
        "ORANGE" to ColorRole.ACCENT,
        "GOLD" to ColorRole.ACCENT,
        "AMBER" to ColorRole.ACCENT,
        "WHITE" to ColorRole.HIGHLIGHT,
        "CREAM" to ColorRole.HIGHLIGHT,
        "IVORY" to ColorRole.HIGHLIGHT,
        "OFF_WHITE" to ColorRole.HIGHLIGHT,
        "BLACK" to ColorRole.SHADOW,
        "CHARCOAL" to ColorRole.SHADOW,
        "DARK_GREY" to ColorRole.SHADOW,
        "DARK_GRAY" to ColorRole.SHADOW,
        "BEIGE" to ColorRole.SKIN,
        "PEACH" to ColorRole.SKIN,
    )

    fun decode(jsonText: String): AnimationSceneCard {
        val root = JSONObject(jsonText.trim())
        val version = root.optInt("schemaVersion", 0)
        require(version == SCHEMA_VERSION) { "Unsupported scene-card schema version: $version" }
        val title = requiredString(root, "title")
        require(title.length <= 100) { "Scene-card title must not exceed 100 characters." }
        val unsupportedArray = root.optJSONArray("unsupportedSubjects")
        val unsupportedSubjects = if (unsupportedArray == null) emptyList() else {
            (0 until unsupportedArray.length()).map { unsupportedArray.optString(it).trim() }
        }
        require(unsupportedSubjects.size <= 32 && unsupportedSubjects.all { it.isNotBlank() && it.length <= 120 }) {
            "unsupportedSubjects must contain at most 32 non-blank subject descriptions of 120 characters or fewer."
        }
        val sceneArray = root.optJSONArray("scenes")
            ?: throw IllegalArgumentException("Scene card is missing its scenes array.")
        require(sceneArray.length() in 1..32) { "A scene card must contain 1..32 scenes." }

        val scenes = (0 until sceneArray.length()).map { sceneIndex ->
            val scene = sceneArray.getJSONObject(sceneIndex)
            val backgroundObject = scene.optJSONObject("background")
                ?: throw IllegalArgumentException("Scene ${sceneIndex + 1} is missing its background.")
            val background = AnimationSceneCardBackground(
                skyColor = parseColor(backgroundObject.optString("skyColor", "SKY_BG"), "background skyColor"),
                groundColor = backgroundObject.optNullableString("groundColor")?.let {
                    parseColor(it, "background groundColor")
                },
                groundY = backgroundObject.optDouble("groundY", 0.78).toFloat(),
            )
            val subjectArray = scene.optJSONArray("subjects")
                ?: throw IllegalArgumentException("Scene ${sceneIndex + 1} is missing its subjects array.")
            require(subjectArray.length() in 1..32) {
                "Scene ${sceneIndex + 1} must contain 1..32 subjects."
            }
            val subjects = (0 until subjectArray.length()).map { subjectIndex ->
                val subject = subjectArray.getJSONObject(subjectIndex)
                val id = requiredString(subject, "id")
                require(SAFE_ID.matches(id) && id.length <= 100) {
                    "Subject ID must use safe characters and be no longer than 100 characters: $id"
                }
                require(!id.startsWith("scene_bg_")) {
                    "Subject ID prefix 'scene_bg_' is reserved for generated scene backgrounds."
                }
                val rawShape = requiredString(subject, "shape")
                val parsedShape = parseShape(rawShape)
                val normalizedRawShape = rawShape.trim().uppercase().replace('-', '_').replace(' ', '_')
                val inferredHint = subject.optNullableString("styleHint")
                    ?: normalizedRawShape.takeIf { it in shapeAliases && it != parsedShape.name }?.lowercase()
                val motionArray = subject.optJSONArray("keyframes")
                val keyframes = if (motionArray == null) emptyList() else {
                    (0 until motionArray.length()).map { keyIndex ->
                        val key = motionArray.getJSONObject(keyIndex)
                        AnimationSceneCardKeyframe(
                            progress = key.optDouble("progress", Double.NaN).toFloat(),
                            x = key.optDouble("x", Double.NaN).toFloat(),
                            y = key.optDouble("y", Double.NaN).toFloat(),
                            rotationDegrees = key.optDouble("rotationDegrees", 0.0).toFloat(),
                            scaleX = key.optDouble("scaleX", 1.0).toFloat(),
                            scaleY = key.optDouble("scaleY", 1.0).toFloat(),
                        )
                    }
                }
                val customPoints = parseOptionalPoints(subject.optJSONArray("points"))
                val actions = parseOptionalActions(subject.optJSONArray("actions"), sceneIndex, subjectIndex)
                val sides = if (subject.has("sides") && !subject.isNull("sides")) subject.optInt("sides", -1) else null
                val cornerRadius = if (subject.has("cornerRadius") && !subject.isNull("cornerRadius")) {
                    subject.optDouble("cornerRadius", Double.NaN).toFloat()
                } else {
                    null
                }
                val holdAtEnd = if (subject.has("holdAtEnd") && !subject.isNull("holdAtEnd")) {
                    subject.optBoolean("holdAtEnd")
                } else {
                    null
                }
                AnimationSceneCardSubject(
                    id = id,
                    name = requiredString(subject, "name"),
                    description = requiredString(subject, "description"),
                    shape = parsedShape,
                    color = parseColor(requiredString(subject, "color"), "subject color"),
                    x = subject.optDouble("x", Double.NaN).toFloat(),
                    y = subject.optDouble("y", Double.NaN).toFloat(),
                    width = subject.optDouble("width", Double.NaN).toFloat(),
                    height = subject.optDouble("height", Double.NaN).toFloat(),
                    motionName = subject.optString("motionName", "scene_motion").trim(),
                    motionIntent = subject.optString("motionIntent", "Follow the described scene action.").trim(),
                    keyframes = keyframes,
                    sides = sides,
                    cornerRadius = cornerRadius,
                    customPoints = customPoints,
                    easing = subject.optNullableString("easing"),
                    direction = subject.optNullableString("direction"),
                    holdAtEnd = holdAtEnd,
                    actions = actions,
                    styleHint = inferredHint,
                    depthPlane = subject.optNullableString("depthPlane"),
                    bounceCount = if (subject.has("bounceCount") && !subject.isNull("bounceCount")) subject.optInt("bounceCount") else null,
                    components = parseOptionalComponents(subject.optJSONArray("components")),
                    approximationNote = subject.optNullableString("approximationNote"),
                    expression = subject.optNullableString("expression"),
                    facingLeft = subject.optBoolean("facingLeft", false),
                    morphTargetShape = subject.optNullableString("morphTargetShape")?.let { parseShape(it) },
                ).also { validateSubject(it, sceneIndex, subjectIndex) }
            }
            require(subjects.map { it.id }.distinct().size == subjects.size) {
                "Scene ${sceneIndex + 1} repeats a subject ID."
            }
            val duration = scene.optDouble("durationSeconds", Double.NaN).toFloat()
            require(duration.isFinite() && duration in 0.5f..30f) {
                "Scene ${sceneIndex + 1} duration must be between 0.5 and 30 seconds."
            }
            require(background.groundY.isFinite() && background.groundY in 0.55f..0.95f) {
                "Scene ${sceneIndex + 1} groundY must be between 0.55 and 0.95."
            }
            val transitionOutRaw = scene.optNullableString("transitionOut")
            val transitionOut = transitionOutRaw?.let { raw ->
                SceneTransitionKind.parseOrNull(raw)
                    ?: throw IllegalArgumentException("Scene ${sceneIndex + 1} has unsupported transitionOut '$raw'.")
            } ?: SceneTransitionKind.CUT
            AnimationSceneCardScene(
                title = requiredString(scene, "title").also {
                    require(it.length <= 120) { "Scene title must not exceed 120 characters." }
                },
                description = scene.optString("description", "").trim().also {
                    require(it.length <= 500) { "Scene description must not exceed 500 characters." }
                },
                durationSeconds = duration,
                background = background,
                subjects = subjects,
                cameraIntent = scene.optNullableString("cameraIntent"),
                transitionOut = transitionOut,
                attachments = parseOptionalAttachments(scene.optJSONArray("attachments"), sceneIndex, subjects.map { it.id }),
                cameraKeyframes = parseOptionalCameraKeyframes(scene.optJSONArray("cameraKeyframes"), sceneIndex),
                relations = parseOptionalRelations(scene.optJSONArray("relations"), sceneIndex, subjects.map { it.id }),
            )
        }
        return AnimationSceneCard(version, title, scenes, unsupportedSubjects).also { validateStableSubjects(it) }
    }

    private fun parseOptionalAttachments(array: JSONArray?, sceneIndex: Int, subjectIds: List<String>): List<AttachmentConstraint> {
        if (array == null) return emptyList()
        require(array.length() <= 16) { "Scene attachments must contain at most 16 constraints." }
        return (0 until array.length()).map { idx ->
            val obj = array.getJSONObject(idx)
            val childId = obj.optString("childId", "").trim()
            val parentId = obj.optString("parentId", "").trim()
            require(childId.isNotBlank() && parentId.isNotBlank() && childId != parentId) {
                "Scene ${sceneIndex + 1} attachment ${idx + 1} needs distinct childId and parentId values."
            }
            require(childId in subjectIds && parentId in subjectIds) {
                "Scene ${sceneIndex + 1} attachment ${idx + 1} references a subject not present in the scene."
            }
            val offsetX = obj.optDouble("offsetX", 0.04).toFloat()
            val offsetY = obj.optDouble("offsetY", -0.02).toFloat()
            val start = obj.optDouble("startProgress", 0.0).toFloat()
            val end = obj.optDouble("endProgress", 1.0).toFloat()
            require(offsetX.isFinite() && offsetX in -0.4f..0.4f && offsetY.isFinite() && offsetY in -0.4f..0.4f &&
                start.isFinite() && start in 0f..1f && end.isFinite() && end in 0f..1f && end > start) {
                "Scene ${sceneIndex + 1} attachment ${idx + 1} contains an invalid offset or progress range."
            }
            AttachmentConstraint(childId, parentId, obj.optString("jointId", "right_arm").trim().ifBlank { "right_arm" }, offsetX, offsetY, start, end)
        }
    }

    private fun parseOptionalCameraKeyframes(array: JSONArray?, sceneIndex: Int): List<CameraShotKeyframe> {
        if (array == null) return emptyList()
        require(array.length() in 2..16) { "Scene ${sceneIndex + 1} camera keyframes must contain 2..16 entries." }
        val keys = (0 until array.length()).map { idx ->
            val obj = array.getJSONObject(idx)
            val progress = obj.optDouble("progress", Double.NaN).toFloat()
            val panX = obj.optDouble("panX", 0.0).toFloat()
            val panY = obj.optDouble("panY", 0.0).toFloat()
            val zoom = obj.optDouble("zoom", 1.0).toFloat()
            require(progress.isFinite() && progress in 0f..1f && panX.isFinite() && panX in -0.4f..0.4f &&
                panY.isFinite() && panY in -0.4f..0.4f && zoom.isFinite() && zoom in 0.6f..2f) {
                "Scene ${sceneIndex + 1} camera keyframe ${idx + 1} contains an out-of-range value."
            }
            CameraShotKeyframe(progress, panX, panY, zoom)
        }
        require(kotlin.math.abs(keys.first().progress) < 0.0001f && kotlin.math.abs(keys.last().progress - 1f) < 0.0001f &&
            keys.zipWithNext().all { (a, b) -> b.progress > a.progress }) {
            "Scene ${sceneIndex + 1} camera keyframes must be strictly ordered and cover progress 0 through 1."
        }
        return keys
    }

    private fun parseOptionalRelations(array: JSONArray?, sceneIndex: Int, subjectIds: List<String>): List<SceneGraphRelation> {
        if (array == null) return emptyList()
        require(array.length() <= 32) { "Scene ${sceneIndex + 1} must contain at most 32 spatial relations." }
        return (0 until array.length()).map { idx ->
            val obj = array.getJSONObject(idx)
            val subjectId = obj.optString("subjectId", "").trim()
            val targetId = obj.optString("targetId", "").trim()
            val rawRelation = obj.optString("relation", "").trim()
            val relation = SpatialRelation.parseOrNull(rawRelation)
                ?: throw IllegalArgumentException("Scene ${sceneIndex + 1} relation ${idx + 1} has unsupported relation '$rawRelation'.")
            require(subjectId.isNotBlank() && targetId.isNotBlank() && subjectId != targetId &&
                subjectId in subjectIds && targetId in subjectIds) {
                "Scene ${sceneIndex + 1} relation ${idx + 1} must reference two distinct subjects in the same scene."
            }
            SceneGraphRelation(subjectId, targetId, relation)
        }
    }

    private fun parseOptionalComponents(array: JSONArray?): List<SubjectComponentSpec> {
        if (array == null) return emptyList()
        require(array.length() in 1..24) { "Composite subject components must contain 1..24 items." }
        return (0 until array.length()).map { idx ->
            val obj = array.getJSONObject(idx)
            SubjectComponentSpec(
                id = obj.optString("id", "comp_$idx").trim().ifBlank { "comp_$idx" },
                primitive = obj.optString("primitive", "RECTANGLE").trim().ifBlank { "RECTANGLE" },
                color = parseColor(obj.optString("color", "CHARACTER"), "component color"),
                offsetX = obj.optDouble("offsetX", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                offsetY = obj.optDouble("offsetY", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                width = obj.optDouble("width", 0.4).toFloat().coerceIn(0.04f, 0.92f),
                height = obj.optDouble("height", 0.4).toFloat().coerceIn(0.04f, 0.92f),
                closed = obj.optBoolean("closed", true),
                smooth = if (obj.has("smooth") && !obj.isNull("smooth")) obj.getBoolean("smooth") else null,
                depthOrder = obj.optInt("depthOrder", idx),
                sides = obj.optInt("sides", 6).coerceIn(3, 16),
                filled = obj.optBoolean("filled", true),
            )
        }
    }

    private fun parseOptionalPoints(array: JSONArray?): List<AnimationDrawingPoint> {
        if (array == null) return emptyList()
        require(array.length() in 2..60) { "Custom subject points must contain 2..60 vertices." }
        return (0 until array.length()).map { idx ->
            val pt = array.getJSONObject(idx)
            val x = pt.optDouble("x", Double.NaN).toFloat()
            val y = pt.optDouble("y", Double.NaN).toFloat()
            require(x.isFinite() && x in 0f..1f && y.isFinite() && y in 0f..1f) {
                "Custom subject point $idx must have finite coordinates inside 0..1."
            }
            AnimationDrawingPoint(x, y)
        }
    }

    private fun parseOptionalActions(
        array: JSONArray?,
        sceneIndex: Int,
        subjectIndex: Int,
    ): List<AnimationSceneCardAction> {
        if (array == null) return emptyList()
        require(array.length() in 1..16) {
            "Scene ${sceneIndex + 1} subject ${subjectIndex + 1} actions must contain 1..16 entries."
        }
        val list = (0 until array.length()).map { idx ->
            val obj = array.getJSONObject(idx)
            val startP = obj.optDouble("startProgress", idx.toDouble() / array.length()).toFloat()
            val endP = obj.optDouble("endProgress", (idx + 1).toDouble() / array.length()).toFloat()
            require(startP.isFinite() && endP.isFinite() && startP in 0f..1f && endP in 0f..1f && endP > startP) {
                "Scene ${sceneIndex + 1} subject ${subjectIndex + 1} action ${idx + 1} has invalid progress range."
            }
            AnimationSceneCardAction(
                action = obj.optString("action", "move").trim().ifBlank { "move" },
                startProgress = startP,
                endProgress = endP,
                fromX = obj.optNullableFloat("fromX"),
                fromY = obj.optNullableFloat("fromY"),
                toX = obj.optNullableFloat("toX"),
                toY = obj.optNullableFloat("toY"),
                direction = obj.optNullableString("direction"),
                easing = obj.optNullableString("easing"),
                speed = obj.optNullableFloat("speed"),
                rotationDegrees = obj.optNullableFloat("rotationDegrees"),
                scaleX = obj.optNullableFloat("scaleX"),
                scaleY = obj.optNullableFloat("scaleY"),
                bounceCount = if (obj.has("bounceCount") && !obj.isNull("bounceCount")) obj.optInt("bounceCount") else null,
                jumpHeight = obj.optNullableFloat("jumpHeight"),
                holdAtEnd = obj.optBoolean("holdAtEnd", false),
                waypoints = parseOptionalPoints(obj.optJSONArray("waypoints")),
            )
        }
        val sorted = list.sortedBy { it.startProgress }
        sorted.zipWithNext().forEach { (prev, next) ->
            require(next.startProgress >= prev.endProgress - 0.0001f) {
                "Scene ${sceneIndex + 1} subject ${subjectIndex + 1} has overlapping sequential actions."
            }
        }
        return sorted
    }

    private fun validateSubject(subject: AnimationSceneCardSubject, sceneIndex: Int, subjectIndex: Int) {
        val label = "Scene ${sceneIndex + 1} subject ${subjectIndex + 1}"
        require(subject.name.isNotBlank() && subject.description.isNotBlank()) {
            "$label needs a name and visual description."
        }
        require(subject.name.length <= 80 && subject.description.length <= 400) {
            "$label name or visual description is too long."
        }
        require(subject.motionName.length <= 80 && subject.motionIntent.length <= 400) {
            "$label motion description is too long."
        }
        require(subject.x.isFinite() && subject.x in 0.05f..0.95f &&
            subject.y.isFinite() && subject.y in 0.05f..0.95f
        ) { "$label position must be normalized to 0.05..0.95." }
        require(subject.width.isFinite() && subject.width in 0.02f..0.85f &&
            subject.height.isFinite() && subject.height in 0.02f..0.85f
        ) { "$label width and height must be normalized to 0.02..0.85." }
        require(subject.motionName.isNotBlank() && subject.motionIntent.isNotBlank()) {
            "$label motion description must not be blank."
        }
        subject.sides?.let { s ->
            require(s in 3..16) { "$label polygon sides must be between 3 and 16." }
        }
        subject.cornerRadius?.let { r ->
            require(r.isFinite() && r in 0.02f..0.45f) { "$label cornerRadius must be between 0.02 and 0.45." }
        }
        if (subject.keyframes.isNotEmpty()) {
            require(subject.keyframes.size in 2..24) { "$label needs 2..24 keyframes for motion." }
            require(abs(subject.keyframes.first().progress) < 0.0001f &&
                abs(subject.keyframes.last().progress - 1f) < 0.0001f
            ) { "$label keyframes must begin at progress 0 and end at progress 1." }
            require(subject.keyframes.zipWithNext().all { (a, b) -> b.progress > a.progress }) {
                "$label keyframe progress values must be strictly increasing."
            }
        }
        subject.keyframes.forEach { key ->
            require(key.progress.isFinite() && key.progress in 0f..1f &&
                key.x.isFinite() && key.x in 0.05f..0.95f &&
                key.y.isFinite() && key.y in 0.05f..0.95f &&
                key.rotationDegrees.isFinite() &&
                key.scaleX.isFinite() && key.scaleX in 0.1f..4f &&
                key.scaleY.isFinite() && key.scaleY in 0.1f..4f
            ) { "$label contains an invalid keyframe." }
        }
    }

    internal fun validateStableSubjects(card: AnimationSceneCard) {
        val identities = mutableMapOf<String, AnimationSceneCardSubject>()
        card.scenes.forEachIndexed { sceneIndex, scene ->
            val idsInScene = HashSet<String>()
            scene.subjects.forEach { subject ->
                require(idsInScene.add(subject.id)) {
                    "Scene ${sceneIndex + 1} contains subject ID '${subject.id}' more than once. " +
                        "Represent one recurring entity once and give its sequential actions a single timeline."
                }
                val previous = identities.putIfAbsent(subject.id, subject)
                if (previous != null) {
                    require(previous.name == subject.name &&
                        previous.description == subject.description &&
                        previous.shape == subject.shape &&
                        previous.color == subject.color &&
                        abs(previous.width - subject.width) < 0.0001f &&
                        abs(previous.height - subject.height) < 0.0001f
                    ) {
                        "Recurring subject ${subject.id} changes its visual identity between scenes."
                    }
                }
            }
        }
    }

    internal fun parseShape(value: String): AnimationSceneCardShape {
        val key = value.trim().uppercase().replace('-', '_').replace(' ', '_')
        shapeAliases[key]?.let { return it }
        return runCatching { AnimationSceneCardShape.valueOf(key) }
            .getOrElse {
                throw IllegalArgumentException(
                    "Unsupported drawing shape '$value'. Supported shapes: " +
                        AnimationSceneCardShape.entries.joinToString(", ") { it.name } + "."
                )
            }
    }

    internal fun parseColor(value: String, field: String): ColorRole {
        val key = value.trim().uppercase().replace('-', '_').replace(' ', '_')
        colorAliases[key]?.let { return it }
        return runCatching { ColorRole.valueOf(key) }
            .getOrElse {
                throw IllegalArgumentException(
                    "Unsupported $field role '$value'. Use a ColorRole supported by Sflip."
                )
            }
    }

    private fun requiredString(objectValue: JSONObject, key: String): String =
        objectValue.optString(key, "").trim().also {
            require(it.isNotBlank()) { "Scene-card field '$key' must not be blank." }
        }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotBlank() }

    private fun JSONObject.optNullableFloat(key: String): Float? {
        if (!has(key) || isNull(key)) return null
        val v = optDouble(key, Double.NaN).toFloat()
        require(v.isFinite()) { "Scene-card numeric field '$key' must be finite." }
        return v
    }
}

/**
 * Reconciles deterministic semantic constraints from the user's natural-language script against
 * a small local model's scene card output.
 *
 * The local model determines scene structure; explicit user constraints (subject colors,
 * ground/background color separation, rectangular vs. square proportions, ground contact,
 * travel direction, stopping holds, stationary preservation, and explicit durations) are
 * strictly honored rather than silently overridden by stale template defaults.
 */
object AnimationSceneCardScriptNormalizer {
    private val colorWordRules: List<Pair<Regex, ColorRole>> = listOf(
        Regex("""\b(sky[\s-]?blue|light[\s-]?blue|cyan)\b""", RegexOption.IGNORE_CASE) to ColorRole.SKY_BG,
        Regex("""\b(dark[\s-]?blue|navy|indigo)\b""", RegexOption.IGNORE_CASE) to ColorRole.FABRIC,
        Regex("""\b(blue|cobalt|azure)\b""", RegexOption.IGNORE_CASE) to ColorRole.WATER,
        Regex("""\b(red|crimson|scarlet|maroon)\b""", RegexOption.IGNORE_CASE) to ColorRole.RED,
        Regex("""\b(grass[\s-]?green|light[\s-]?green|olive)\b""", RegexOption.IGNORE_CASE) to ColorRole.GROUND_PROP,
        Regex("""\b(green|emerald|lime)\b""", RegexOption.IGNORE_CASE) to ColorRole.FOLIAGE,
        Regex("""\b(silver|metallic|steel)\b""", RegexOption.IGNORE_CASE) to ColorRole.METAL,
        Regex("""\b(gray|grey|slate|concrete)\b""", RegexOption.IGNORE_CASE) to ColorRole.STONE,
        Regex("""\b(brown|wooden|wood|tan|cardboard)\b""", RegexOption.IGNORE_CASE) to ColorRole.WOOD,
        Regex("""\b(yellow|orange|gold|golden|amber)\b""", RegexOption.IGNORE_CASE) to ColorRole.ACCENT,
        Regex("""\b(white|cream|ivory)\b""", RegexOption.IGNORE_CASE) to ColorRole.HIGHLIGHT,
        Regex("""\b(black|charcoal)\b""", RegexOption.IGNORE_CASE) to ColorRole.SHADOW,
    )

    private val durationSecPattern = Regex("""\b(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s)\b""", RegexOption.IGNORE_CASE)
    private val durationFramePattern = Regex("""\b(\d+)\s*frames?\b""", RegexOption.IGNORE_CASE)
    private val groundMentionPattern = Regex(
        """\b(?:flat\s+|level\s+|plain\s+|solid\s+|smooth\s+)?(?:(?:dark|light|sky|grass)\s+)?(?:[a-z]+\s+){0,2}(floor|ground|surface|road|pavement|platform|grass|lawn|sand|snow)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val skyMentionPattern = Regex(
        """\b(?:(?:clear|bright|dark|light|night|evening|sunset|plain|solid)\s+)?(?:[a-z]+\s+){0,2}(sky|background|backdrop|wall)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val downwardPattern = Regex(
        """\b(fall|falls|falling|drop|drops|dropping|downward|from\s+above|top\s+to\s+bottom)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val upwardPattern = Regex(
        """\b(rise|rises|rising|ascend|ascends|upward|bottom\s+to\s+top|floats?\s+up)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val horizontalTravelPattern = Regex(
        """\b(slide|slides|sliding|move|moves|moving|glide|glides|gliding|roll|rolls|rolling|walk|walks|walking|run|runs|running|drive|drives|driving|cross|crosses|crossing|travel|travels|shift|shifts|skid|skids|push|pushes|drag|drags|fly|flies|flying|drift|drifts)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val stopHoldPattern = Regex(
        """\b(stop[_\s-]?and[_\s-]?hold|then\s+stops?|and\s+stops?|comes?\s+to\s+a\s+(?:stop|halt|rest)|halts?|settles?|holds?\s+(?:at|its|the\s+final)|stops?\s+(?:at|on)\s+the|rests?\s+(?:at|on)\s+the|freezes?)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val pureStationaryPattern = Regex(
        """\b(stays?\s+still|remains?\s+(?:still|stationary|motionless)|is\s+stationary|does\s+not\s+move|doesn't\s+move|never\s+moves|completely\s+still|static\s+hold)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val holdSceneMotionPattern = Regex(
        """\b(stop[_\s-]?and[_\s-]?hold|hold|holds|holding|stop|stops|stopped|rest|rests|resting|still|stationary|idle|motionless|wait|freeze)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val groundContactPattern = Regex(
        """\b(across|along|on|over|upon)\s+(?:a\s+|an\s+|the\s+)?(?:[a-z]+\s+){0,3}(floor|ground|surface|road|pavement|platform|grass|lawn)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val squarePattern = Regex("""\b(square|cube)\b""", RegexOption.IGNORE_CASE)
    private val rectangularPattern = Regex("""\b(rectangular|rectangle|oblong|wide|long|flat|horizontal)\b""", RegexOption.IGNORE_CASE)
    private val roundedPattern = Regex("""\b(rounded[\s-]?(?:rectangle|rect|box|square|corners?))\b""", RegexOption.IGNORE_CASE)
    private val tallPattern = Regex("""\b(tall|vertical|upright|pillar|tower|slender)\b""", RegexOption.IGNORE_CASE)

    /** Backwards-compatible entry point returning the reconciled [AnimationSceneCard]. */
    fun normalize(card: AnimationSceneCard, script: String): AnimationSceneCard =
        reconcile(card, script).card

    /** Reconciles [card] against [script] and returns both the updated card and a list of repairs. */
    fun reconcile(
        card: AnimationSceneCard,
        script: String,
        fps: Int? = null,
    ): SceneCardNormalizationResult {
        val repairs = mutableListOf<String>()
        val scriptTrimmed = script.trim()

        // Step 1: Resolve each subject against its own script span before canonicalizing identity.
        // This prevents one actor's motion and appearance cues from being copied to every subject.
        val singleUniqueSubject = card.scenes.flatMap { it.subjects }.map { it.id }.distinct().size == 1
        val canonicalIdentity = LinkedHashMap<String, CanonicalVisualIdentity>()
        card.scenes.forEach { scene ->
            scene.subjects.forEach { subject ->
                if (subject.id !in canonicalIdentity) {
                    val scope = subjectScriptScope(subject, scene.subjects, scriptTrimmed)
                    val scopedText = scope.appearanceText.ifBlank { if (scene.subjects.size == 1) scriptTrimmed else "" }
                    canonicalIdentity[subject.id] = reconcileIdentity(
                        subject = subject,
                        script = scriptTrimmed,
                        subjectScript = scopedText,
                        allowSingleSubjectScriptScan = singleUniqueSubject || scene.subjects.size == 1,
                        repairs = repairs,
                    )
                }
            }
        }

        // Step 2: Explicit duration reconciliation for single-scene scripts.
        val explicitDurationSec = extractExplicitDurationSeconds(scriptTrimmed, fps)

        // Step 3: Explicit background/ground cues from the script.
        val scriptGroundMention = groundMentionPattern.find(scriptTrimmed)?.value
        val scriptGroundColor = scriptGroundMention?.let { matchFirstColor(it) }
        val scriptSkyMention = skyMentionPattern.find(scriptTrimmed)?.value
        val scriptSkyColor = scriptSkyMention?.let { matchSkyColor(it) }

        // Track last raw and repaired positions across scenes for clean multi-scene hold continuity.
        val lastRawEndX = mutableMapOf<String, Float>()
        val lastRepairedEndX = mutableMapOf<String, Float>()
        val lastRepairedEndY = mutableMapOf<String, Float>()

        val reconciledScenes = card.scenes.mapIndexed { sceneIndex, scene ->
            val duration = if (card.scenes.size == 1 && explicitDurationSec != null &&
                explicitDurationSec in 0.5f..30f &&
                abs(scene.durationSeconds - explicitDurationSec) > 0.05f
            ) {
                repairs += "scene ${sceneIndex + 1}: durationSeconds ${scene.durationSeconds} -> $explicitDurationSec (matched explicit script timing)"
                explicitDurationSec
            } else {
                scene.durationSeconds
            }

            val background = reconcileBackground(
                bg = scene.background,
                sceneIndex = sceneIndex,
                hasGroundMention = scriptGroundMention != null,
                scriptGroundColor = scriptGroundColor,
                scriptSkyColor = scriptSkyColor,
                repairs = repairs,
            )

            val subjects = scene.subjects.map { rawSubject ->
                val identity = canonicalIdentity.getValue(rawSubject.id)
                val baseSubject = rawSubject.copy(
                    shape = identity.shape,
                    color = identity.color,
                    width = identity.width,
                    height = identity.height,
                )
                val subjectScope = subjectScriptScope(baseSubject, scene.subjects, scriptTrimmed)
                val subjectScript = subjectScope.motionText.ifBlank { if (scene.subjects.size == 1) scriptTrimmed else "" }
                val subjectConstraints = ActionSemanticsRegistry.extractScriptMotionConstraints(subjectScript)
                val motionText = "${baseSubject.motionName} ${baseSubject.motionIntent}"
                val hasScopedAction = scopedActionPattern.containsMatchIn(
                    ActionSemanticsRegistry.stripNegatedMotionClauses(subjectScript),
                )
                val isExplicitHoldScene = holdSceneMotionPattern.containsMatchIn(baseSubject.motionName) &&
                    !horizontalTravelPattern.containsMatchIn(baseSubject.motionName) &&
                    !hasScopedAction &&
                    (baseSubject.keyframes.isEmpty() || isStaticKeyframes(baseSubject.keyframes))
                val subjectIsPureStationary =
                    (subjectConstraints.isPureStationary && !hasScopedAction) ||
                    (holdSceneMotionPattern.containsMatchIn(motionText) && !hasScopedAction &&
                        (baseSubject.keyframes.isEmpty() || isStaticKeyframes(baseSubject.keyframes))) ||
                    (isExplicitHoldScene && card.scenes.size > 1 && sceneIndex > 0) ||
                    (pureStationaryPattern.containsMatchIn(motionText) &&
                        !horizontalTravelPattern.containsMatchIn(motionText) && !hasScopedAction)
                val subjectHasGroundContact = groundContactPattern.containsMatchIn(subjectScript)

                val rawStartX = rawSubject.keyframes.firstOrNull()?.x ?: rawSubject.x
                val rawEndX = rawSubject.keyframes.lastOrNull()?.x ?: rawSubject.x

                val hasExplicitActions = baseSubject.actions.isNotEmpty()
                val requestedKinds = requestedMotionKinds(subjectScript)
                val explicitActionKinds = baseSubject.actions.map { MotionKind.infer(it.action.replace('_', ' ')) }
                val actionsContradictScript = hasExplicitActions && (
                    (hasScopedAction && baseSubject.actions.all {
                        holdSceneMotionPattern.containsMatchIn(it.action) ||
                            MotionKind.infer(it.action.replace('_', ' ')) == MotionKind.STOP_AND_HOLD
                    } && MotionKind.infer(subjectScript) != MotionKind.STOP_AND_HOLD) ||
                    (requestedKinds.isNotEmpty() && explicitActionKinds.any { it !in requestedKinds })
                )
                if (actionsContradictScript) {
                    repairs += "subject '${rawSubject.id}' scene ${sceneIndex + 1}: rejected explicit action timeline that conflicts with script motion intent"
                }
                val motionSubject = if (actionsContradictScript) {
                    val fallbackKind = requestedKinds.firstOrNull() ?: MotionKind.infer(subjectScript)
                    baseSubject.copy(
                        actions = emptyList(),
                        motionName = fallbackKind.name.lowercase(),
                        motionIntent = subjectScript,
                    )
                } else {
                    baseSubject
                }
                val updated = if (hasExplicitActions && !actionsContradictScript) {
                    baseSubject
                } else if (subjectIsPureStationary) {
                    // Preserve stationary object; if this is a later hold scene whose model X was stale,
                    // inherit continuity from the previous scene's repaired end position.
                    val prevRaw = lastRawEndX[rawSubject.id]
                    val prevRepairedX = lastRepairedEndX[rawSubject.id]
                    val prevRepairedY = lastRepairedEndY[rawSubject.id]
                    val inheritedX = if (sceneIndex > 0 && prevRaw != null && prevRepairedX != null &&
                        abs(rawStartX - prevRaw) < 0.02f && abs(prevRepairedX - rawStartX) >= 0.05f
                    ) {
                        repairs += "subject '${rawSubject.id}' scene ${sceneIndex + 1}: hold x $rawStartX -> $prevRepairedX (continuity from previous scene)"
                        prevRepairedX
                    } else {
                        baseSubject.x
                    }
                    val groundY = background.groundColor?.let { background.groundY }
                    val inheritedY = if (sceneIndex > 0 && prevRepairedY != null &&
                        abs(rawSubject.y - prevRepairedY) > 0.02f && subjectHasGroundContact
                    ) {
                        prevRepairedY
                    } else if (groundY != null && subjectHasGroundContact &&
                        shouldSnapToGround(baseSubject, groundY)
                    ) {
                        computeRestY(baseSubject, groundY)
                    } else {
                        baseSubject.y
                    }
                    val keys = if (baseSubject.keyframes.isEmpty()) {
                        emptyList()
                    } else {
                        listOf(
                            baseSubject.keyframes.first().copy(progress = 0f, x = inheritedX, y = inheritedY),
                            baseSubject.keyframes.last().copy(progress = 1f, x = inheritedX, y = inheritedY),
                        )
                    }
                    baseSubject.copy(x = inheritedX, y = inheritedY, keyframes = keys)
                } else {
                    reconcileMotion(
                        rawSubject = motionSubject,
                        sceneIndex = sceneIndex,
                        background = background,
                        script = subjectScript,
                        scriptDirection = subjectConstraints.explicitHorizontalDirection,
                        scriptForbidsHorizontal = subjectConstraints.forbidHorizontalMovement,
                        scriptWantsStopHold = subjectConstraints.wantsStopHold,
                        scriptHasGroundContact = subjectHasGroundContact,
                        repairs = repairs,
                    )
                }

                lastRawEndX[rawSubject.id] = rawEndX
                lastRepairedEndX[rawSubject.id] = updated.keyframes.lastOrNull()?.x ?: updated.x
                lastRepairedEndY[rawSubject.id] = updated.keyframes.lastOrNull()?.y ?: updated.y
                updated
            }

            scene.copy(
                durationSeconds = duration,
                background = background,
                subjects = subjects,
            )
        }

        val resultCard = card.copy(scenes = reconciledScenes)
        return SceneCardNormalizationResult(resultCard, repairs)
    }

    internal data class SubjectScriptScope(
        val appearanceText: String,
        val motionText: String,
    )

    /**
     * Extract only action kinds explicitly named in this subject's script span.
     * MotionKind.infer defaults unknown words to MOVE, so unknown n-grams are ignored.
     */
    private fun requestedMotionKinds(script: String): Set<MotionKind> {
        val cleaned = ActionSemanticsRegistry.stripNegatedMotionClauses(script)
        val tokens = Regex("[A-Za-z_]+")
            .findAll(cleaned)
            .map { it.value.replace('_', ' ') }
            .toList()
        val kinds = linkedSetOf<MotionKind>()
        for (start in tokens.indices) {
            for (end in start..minOf(start + 2, tokens.lastIndex)) {
                val kind = MotionKind.infer(tokens.subList(start, end + 1).joinToString(" "))
                if (kind != MotionKind.MOVE) kinds += kind
            }
        }
        if (Regex("""\b(move|moves|moving|drive|drives|driving|travel|travels|cross|crosses|drift|drifts|push|pushes|drag|drags|shift|shifts|launch|launches|rise|rises|float|floats)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(cleaned)
        ) {
            kinds += MotionKind.MOVE
        }
        return kinds
    }

    internal val scopedActionPattern = Regex(
        """\b(bounce|rebound|jump|hop|leap|fly|flap|swim|wave|danc|twirl|sway|open|close|morph|transform|pick\s+up|lift|grab|place|put\s+down|talk|converse|react|grow|bloom|sprout|run|walk|roll|fall|drop|slide|glide|move|drive|travel|cross|drift|push|drag|shift|rotate|spin|turn|shrink|expand|follow|launch|rise|float|stop|halt|settle)\w*\b""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Extracts a conservative subject-local script span. Appearance words immediately before
     * the subject are retained; action text ends at another known subject or a clause boundary.
     */
    internal fun subjectScriptScope(
        subject: AnimationSceneCardSubject,
        peers: List<AnimationSceneCardSubject>,
        script: String,
    ): SubjectScriptScope {
        fun primaryAliases(value: AnimationSceneCardSubject): List<String> =
            listOf(value.name, value.styleHint.orEmpty())
                .flatMap { raw ->
                    val cleaned = raw.lowercase().replace('-', ' ').trim()
                    if (cleaned.isBlank()) emptyList() else listOf(cleaned) + cleaned.split(Regex("""\s+"""))
                }
                .map { it.trim() }
                .filter { it.length >= 3 && it !in STOP_WORDS }
                .distinct()
                .sortedByDescending { it.length }

        fun patternFor(values: List<String>): Regex? {
            if (values.isEmpty()) return null
            val alternatives = values.joinToString("|") { value ->
                value.split(Regex("""\s+""")).joinToString("""\s+""") { Regex.escape(it) } +
                    when {
                        value.endsWith("x") -> """(?:es)?"""
                        value.endsWith("s") -> ""
                        else -> """s?"""
                    }
            }
            return Regex("""\b(?:$alternatives)\b""", RegexOption.IGNORE_CASE)
        }

        val objectPrepositionPattern = Regex(
            """\b(from|to|toward|towards|on|onto|into|in|across|beside|near|under|over|through|at|by|with|of|off|around|along|above|below|behind|between|inside|outside|past|alongside|beneath)\b""",
            RegexOption.IGNORE_CASE,
        )
        val directObjectActionPattern = Regex(
            """\b(open|opens|opened|opening|close|closes|closed|closing|push|pushes|pushed|pull|pulls|pulled|drag|drags|dragged|move|moves|moved|moving|carry|carries|carried|throw|throws|threw|kick|kicks|kicked|lift|lifts|lifted|pick\s+up|picks\s+up|picked\s+up|grab|grabs|grabbed|drop|drops|dropped|place|places|placed|hold|holds|held)\b""",
            RegexOption.IGNORE_CASE,
        )
        val directObjectStaticPattern = Regex(
            """\b(watch|watches|watched|see|sees|saw|touch|touches|touched|look\s+at|looks\s+at|looked\s+at)\b""",
            RegexOption.IGNORE_CASE,
        )
        val directionalPhrasePattern = Regex(
            """\bfrom\s+(?:the\s+)?left\s+to\s+(?:the\s+)?right\b|\bfrom\s+right\s+to\s+left\b""",
            RegexOption.IGNORE_CASE,
        )
        val verticalMotionCuePattern = Regex(
            """\b(up|upward|rise|rises|rising|ascend|ascends|ascending|above|higher|down|downward|fall|falls|falling|descend|descends|descending|below|lower)\b""",
            RegexOption.IGNORE_CASE,
        )
        val clauseBoundary = Regex("""\b(?:while|whereas|meanwhile|but)\b|[;.!?]""", RegexOption.IGNORE_CASE)

        fun mentionContext(before: String): Pair<String, MatchResult?> {
            val preposition = objectPrepositionPattern.findAll(before).lastOrNull()
            val directAction = directObjectActionPattern.findAll(before).lastOrNull()
            val directStatic = directObjectStaticPattern.findAll(before).lastOrNull()
            val latestDirect = listOfNotNull(directAction, directStatic).maxByOrNull { it.range.first }
            val directionalTo = preposition?.value.equals("to", ignoreCase = true) &&
                directionalPhrasePattern.containsMatchIn(before)
            if (preposition != null && !directionalTo &&
                (latestDirect == null || preposition.range.first > latestDirect.range.first)
            ) {
                return "prepositional" to preposition
            }
            if (latestDirect != null) {
                val gap = before.substring(latestDirect.range.last + 1)
                    .split(Regex("""\s+"""))
                    .filter { it.isNotBlank() }
                val startsIndependentClause = gap.any {
                    it.trim(',', ';', ':').lowercase() in setOf("and", "while", "whereas", "meanwhile", "but", "then")
                }
                if (!startsIndependentClause && gap.size <= 5) {
                    return if (latestDirect === directAction) "direct_action" to latestDirect
                    else "direct_static" to latestDirect
                }
            }
            return "none" to null
        }

        fun objectModifierPrefix(before: String, anchor: MatchResult?): String {
            if (anchor == null) return ""
            return before.substring(anchor.range.last + 1)
                .split(Regex("""\s+"""))
                .filter { it.isNotBlank() && it.lowercase() !in setOf("a", "an", "the") }
                .takeLast(3)
                .joinToString(" ")
        }

        val peerSubjects = peers.filter { it.id != subject.id }
        val peerPrimaryAliases = peerSubjects.flatMap(::primaryAliases).toSet()
        fun aliases(value: AnimationSceneCardSubject): List<String> {
            val primary = primaryAliases(value)
            // Broad shape synonyms are fallback-only: generic ANIMAL/VEHICLE aliases must not
            // let a cat claim a dog's clause when the model already names both species.
            val primaryMatchesScript = patternFor(primary)?.containsMatchIn(script) == true
            val shapeFallback = shapeKeywords(value.shape).filter {
                it !in peerPrimaryAliases && it !in STOP_WORDS && it.length >= 3
            }
            return (if (primaryMatchesScript) primary else primary + shapeFallback)
                .distinct()
                .sortedByDescending { it.length }
        }

        val ownPattern = patternFor(aliases(subject)) ?: return SubjectScriptScope("", "")
        val peerPattern = patternFor(peerSubjects.flatMap { aliases(it) }.distinct())
        val ownMatches = ownPattern.findAll(script).toList()
        if (ownMatches.isEmpty()) return SubjectScriptScope("", "")
        val appearanceParts = mutableListOf<String>()
        val motionParts = mutableListOf<String>()
        ownMatches.forEach { match ->
            val before = script.substring(0, match.range.first)
            val context = mentionContext(before)
            val priorBoundary = clauseBoundary.findAll(before).lastOrNull()?.range?.last?.plus(1) ?: 0
            val afterIndex = match.range.last + 1
            val after = script.substring(afterIndex)
            val nextBoundary = clauseBoundary.find(after)?.range?.first?.let { afterIndex + it } ?: script.length
            val nextPeer = peerPattern?.findAll(script, afterIndex)
                ?.firstOrNull { peerMatch ->
                    peerMatch.range.first < nextBoundary &&
                        mentionContext(script.substring(0, peerMatch.range.first)).first == "none"
                }?.range?.first
            val end = min(nextBoundary, nextPeer ?: nextBoundary)
            val prefix = script.substring(priorBoundary, match.range.first)
                .split(Regex("""\s+"""))
                .filter { it.isNotBlank() }
                .takeLast(4)
                .joinToString(" ")
            val noun = script.substring(match.range.first, match.range.last + 1)
            val suffix = script.substring(afterIndex, end)
            val modifierPrefix = objectModifierPrefix(before, context.second)

            val appearancePrefix = if (context.first == "none") prefix else modifierPrefix
            appearanceParts += listOf(appearancePrefix, noun, if (context.first == "none") suffix else "")
                .filter { it.isNotBlank() }.joinToString(" ")

            val motionText = when (context.first) {
                "prepositional" -> ""
                "direct_static" -> listOf(noun, suffix).filter { it.isNotBlank() }.joinToString(" ")
                "direct_action" -> {
                    val actionPrefix = context.second?.let { before.substring(it.range.first) }.orEmpty()
                    val suffixConstraints = ActionSemanticsRegistry.extractScriptMotionConstraints(suffix)
                    val suffixHasSpatialIntent = suffixConstraints.explicitHorizontalDirection != 0 ||
                        suffixConstraints.forbidHorizontalMovement ||
                        groundContactPattern.containsMatchIn(suffix) ||
                        verticalMotionCuePattern.containsMatchIn(suffix)
                    listOf(actionPrefix, noun, if (suffixHasSpatialIntent) suffix else "")
                        .filter { it.isNotBlank() }.joinToString(" ")
                }
                else -> {
                    val prefixConstraints = ActionSemanticsRegistry.extractScriptMotionConstraints(prefix)
                    val prefixHasIntent = prefixConstraints.explicitHorizontalDirection != 0 ||
                        prefixConstraints.forbidHorizontalMovement || groundContactPattern.containsMatchIn(prefix)
                    listOf(if (prefixHasIntent) prefix else "", noun, suffix)
                        .filter { it.isNotBlank() }.joinToString(" ")
                }
            }
            if (motionText.isNotBlank()) motionParts += motionText
        }
        return SubjectScriptScope(
            appearanceText = appearanceParts.distinct().joinToString(" "),
            motionText = motionParts.distinct().joinToString(" "),
        )
    }

    private data class CanonicalVisualIdentity(
        val shape: AnimationSceneCardShape,
        val color: ColorRole,
        val width: Float,
        val height: Float,
    )

    private fun reconcileIdentity(
        subject: AnimationSceneCardSubject,
        script: String,
        subjectScript: String,
        allowSingleSubjectScriptScan: Boolean,
        repairs: MutableList<String>,
    ): CanonicalVisualIdentity {
        val appearance = stripEnvironmentClauses("${subject.name} ${subject.description}")

        // 1. Shape refinement (e.g. rounded rectangle when explicitly asked).
        val shapeText = "$appearance $subjectScript" + if (allowSingleSubjectScriptScan) " $script" else ""
        val shape = if (subject.shape == AnimationSceneCardShape.RECTANGLE &&
            roundedPattern.containsMatchIn(shapeText)
        ) {
            repairs += "subject '${subject.id}': shape RECTANGLE -> ROUNDED_RECTANGLE (explicitly requested rounded corners)"
            AnimationSceneCardShape.ROUNDED_RECTANGLE
        } else {
            subject.shape
        }

        // 2. Color reconciliation: appearance -> subject-scoped script phrase -> single-subject stripped script.
        val appearanceColor = matchFirstColor(appearance)
        val scopedScriptColor = matchSubjectScopedColor(subject, subjectScript)
        val fallbackSingleColor = if (allowSingleSubjectScriptScan && appearanceColor == null && scopedScriptColor == null) {
            val stripped = stripEnvironmentClauses(script)
            val distinctMatches = colorWordRules
                .filter { (pattern, _) -> pattern.containsMatchIn(stripped) }
                .map { it.second }
                .distinct()
            if (distinctMatches.size == 1) distinctMatches.single() else null
        } else {
            null
        }
        val reconciledColor = appearanceColor ?: scopedScriptColor ?: fallbackSingleColor ?: subject.color
        if (reconciledColor != subject.color) {
            repairs += "subject '${subject.id}': color ${subject.color.name} -> ${reconciledColor.name} (matched script/description)"
        }

        // 3. Aspect-ratio / proportion reconciliation.
        var width = subject.width
        var height = subject.height
        val proportionText = "${subject.name} ${subject.description} ${stripEnvironmentClauses(subjectScript)}" +
            if (allowSingleSubjectScriptScan) " ${stripEnvironmentClauses(script)}" else ""
        val explicitlySquare = squarePattern.containsMatchIn(proportionText) && !rectangularPattern.containsMatchIn(proportionText)
        val explicitlyRectangular = rectangularPattern.containsMatchIn(proportionText)
        val explicitlyTall = tallPattern.containsMatchIn(proportionText)

        when (shape) {
            AnimationSceneCardShape.RECTANGLE,
            AnimationSceneCardShape.ROUNDED_RECTANGLE,
            AnimationSceneCardShape.BOX -> {
                if (!explicitlySquare) {
                    if (explicitlyTall && height <= width + 0.03f) {
                        val nextW = min(width, 0.14f).coerceIn(0.06f, 0.35f)
                        val nextH = max(height, 0.26f).coerceIn(0.18f, 0.60f)
                        repairs += "subject '${subject.id}': dimensions ${width}x$height -> ${nextW}x$nextH (tall proportion)"
                        width = nextW
                        height = nextH
                    } else if ((explicitlyRectangular && width <= height + 0.04f) ||
                        abs(width - height) < 0.03f
                    ) {
                        val nextW = max(width, 0.24f).coerceIn(0.16f, 0.65f)
                        val nextH = min(height, 0.15f).coerceIn(0.08f, (nextW * 0.65f).coerceAtLeast(0.08f))
                        repairs += "subject '${subject.id}': dimensions ${width}x$height -> ${nextW}x$nextH (rectangular proportion)"
                        width = nextW
                        height = nextH
                    }
                }
            }
            AnimationSceneCardShape.VEHICLE -> {
                if (width <= height + 0.04f) {
                    val nextW = max(width, 0.28f).coerceIn(0.18f, 0.60f)
                    val nextH = min(height, 0.16f).coerceIn(0.09f, 0.35f)
                    repairs += "subject '${subject.id}': dimensions ${width}x$height -> ${nextW}x$nextH (vehicle landscape proportion)"
                    width = nextW
                    height = nextH
                }
            }
            AnimationSceneCardShape.HUMAN, AnimationSceneCardShape.TREE -> {
                if (height <= width + 0.02f) {
                    val nextW = min(width, 0.18f).coerceIn(0.08f, 0.40f)
                    val nextH = max(height, 0.32f).coerceIn(0.20f, 0.70f)
                    repairs += "subject '${subject.id}': dimensions ${width}x$height -> ${nextW}x$nextH (upright proportion)"
                    width = nextW
                    height = nextH
                }
            }
            else -> Unit
        }

        return CanonicalVisualIdentity(shape, reconciledColor, width, height)
    }

    private fun reconcileBackground(
        bg: AnimationSceneCardBackground,
        sceneIndex: Int,
        hasGroundMention: Boolean,
        scriptGroundColor: ColorRole?,
        scriptSkyColor: ColorRole?,
        repairs: MutableList<String>,
    ): AnimationSceneCardBackground {
        var sky = scriptSkyColor ?: bg.skyColor
        if (scriptSkyColor != null && scriptSkyColor != bg.skyColor) {
            repairs += "scene ${sceneIndex + 1} background: skyColor ${bg.skyColor.name} -> ${scriptSkyColor.name}"
        }
        var ground = bg.groundColor
        if (ground == null && hasGroundMention) {
            ground = scriptGroundColor ?: ColorRole.STONE
            repairs += "scene ${sceneIndex + 1} background: added missing groundColor ${ground.name}"
        } else if (ground != null && scriptGroundColor != null && ground != scriptGroundColor) {
            repairs += "scene ${sceneIndex + 1} background: groundColor ${ground.name} -> ${scriptGroundColor.name}"
            ground = scriptGroundColor
        }
        // Sky and floor must remain visually distinct even when the script uses the same
        // generic grey word for both. Prefer a lighter neutral sky over recoloring the floor.
        if (ground != null && sky == ground) {
            // Preserve the requested floor color and use the sky palette role for the sky.
            // A neutral grey floor should not turn the sky into metallic grey.
            val replacement = if (ground == ColorRole.SKY_BG) ColorRole.HIGHLIGHT else ColorRole.SKY_BG
            repairs += "scene ${sceneIndex + 1} background: separated skyColor ${sky.name} -> ${replacement.name} to contrast with groundColor ${ground.name}"
            sky = replacement
        }
        return bg.copy(skyColor = sky, groundColor = ground)
    }

    private fun reconcileMotion(
        rawSubject: AnimationSceneCardSubject,
        sceneIndex: Int,
        background: AnimationSceneCardBackground,
        script: String,
        scriptDirection: Int,
        scriptForbidsHorizontal: Boolean,
        scriptWantsStopHold: Boolean,
        scriptHasGroundContact: Boolean,
        repairs: MutableList<String>,
    ): AnimationSceneCardSubject {
        val cleanedScript = ActionSemanticsRegistry.stripNegatedMotionClauses(script)
        val rawMotionText = "${rawSubject.motionName} ${rawSubject.motionIntent}"
        val cleanedMotionText = ActionSemanticsRegistry.stripNegatedMotionClauses(rawMotionText)
        val combinedMotionText = "$cleanedMotionText $cleanedScript"
        val inferredKind = MotionKind.infer(combinedMotionText)
        val modelClaimsHold = holdSceneMotionPattern.containsMatchIn(rawSubject.motionName) ||
            pureStationaryPattern.containsMatchIn(rawMotionText)
        val scriptRequestsActiveMotion = scopedActionPattern.containsMatchIn(cleanedScript)
        var subject = if (modelClaimsHold && scriptRequestsActiveMotion && inferredKind != MotionKind.STOP_AND_HOLD) {
            rawSubject.copy(motionName = inferredKind.name.lowercase())
        } else {
            rawSubject
        }
        val motionText = "${subject.motionName} ${subject.motionIntent}"
        val contract = ActionSemanticsRegistry.contractFor(inferredKind)
        val modelDirection = MotionDirection.parseOrNull(subject.direction)
        // For in-place-by-default actions (bounce, jump, fall, wave, sway, grow, converse, react, morph),
        // model-invented horizontal direction is ignored unless the user's non-negated script requests it.
        val suppressModelDir = scriptForbidsHorizontal ||
            (contract.forbidHorizontalWhenUnqualified && scriptDirection == 0)
        val explicitDir = if (suppressModelDir) null else modelDirection
        val motionTextDir = if (suppressModelDir) 0 else ActionSemanticsRegistry.detectHorizontalDirection(motionText)

        val localDir = when {
            scriptForbidsHorizontal -> 0
            explicitDir == MotionDirection.LEFT_TO_RIGHT -> 1
            explicitDir == MotionDirection.RIGHT_TO_LEFT -> -1
            motionTextDir != 0 -> motionTextDir
            scriptDirection != 0 -> scriptDirection
            // "moves across the grass" names no side: travel the reading way (left to right) instead of standing still.
            Regex("""\bacross\b""", RegexOption.IGNORE_CASE).containsMatchIn(cleanedScript) -> 1
            // "walks to the park", "runs home": a travel verb with no side and no path of its own also goes left to right.
            subject.keyframes.let { k -> k.size < 2 || abs(k.last().x - k.first().x) < 0.05f } &&
                horizontalTravelPattern.containsMatchIn(cleanedScript) -> 1
            else -> 0
        }

        val isHorizontalTravel = when {
            scriptForbidsHorizontal -> false
            contract.forbidHorizontalWhenUnqualified -> scriptDirection != 0
            else -> contract.allowsImplicitHorizontalTravel ||
                horizontalTravelPattern.containsMatchIn(combinedMotionText)
        }
        val wantsHold = subject.holdAtEnd == true ||
            inferredKind == MotionKind.STOP_AND_HOLD ||
            stopHoldPattern.containsMatchIn(motionText) ||
            scriptWantsStopHold

        val groundY = background.groundColor?.let { background.groundY }
        val restY = groundY?.let { computeRestY(subject, it) }

        // Keep horizontal ground motion seated cleanly on the floor surface instead of floating at y=0.5.
        val snapFloor = restY != null &&
            (scriptHasGroundContact || groundContactPattern.containsMatchIn(motionText)) &&
            inferredKind !in setOf(MotionKind.FALL, MotionKind.BOUNCE) &&
            shouldSnapToGround(subject, groundY)

        if (localDir != 0 && isHorizontalTravel) {
            val halfW = subject.width * 0.45f
            val leftX = if (subject.width <= 0.34f) 0.2f else (halfW + 0.05f).coerceIn(0.2f, 0.42f)
            val rightX = if (subject.width <= 0.34f) 0.8f else (1f - halfW - 0.05f).coerceIn(0.58f, 0.8f)
            val startX = if (localDir > 0) leftX else rightX
            val endX = if (localDir > 0) rightX else leftX

            val keys = subject.keyframes
            val missingKeys = keys.size < 2
            val staticKeys = keys.size >= 2 && abs(keys.last().x - keys.first().x) < 0.05f
            val reversedKeys = keys.size >= 2 && (keys.last().x - keys.first().x) * localDir < -0.05f

            if (missingKeys || staticKeys || reversedKeys) {
                val baseFirst = keys.firstOrNull() ?: AnimationSceneCardKeyframe(0f, startX, subject.y, 0f, 1f, 1f)
                val baseLast = keys.lastOrNull() ?: AnimationSceneCardKeyframe(1f, endX, subject.y, 0f, 1f, 1f)
                val travelY = if (snapFloor && restY != null) restY else baseFirst.y
                val repairedKeys = if (wantsHold || staticKeys) {
                    listOf(
                        baseFirst.copy(progress = 0f, x = startX, y = travelY),
                        baseFirst.copy(progress = 0.8f, x = endX, y = travelY),
                        baseLast.copy(progress = 1f, x = endX, y = travelY),
                    )
                } else {
                    listOf(
                        baseFirst.copy(progress = 0f, x = startX, y = travelY),
                        baseLast.copy(progress = 1f, x = endX, y = travelY),
                    )
                }
                val reason = when {
                    missingKeys -> "missing keyframes"
                    reversedKeys -> "reversed direction"
                    else -> "static horizontal keyframes (${keys.first().x} -> ${keys.last().x})"
                }
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: repaired horizontal $inferredKind ($reason -> $startX to $endX, y=$travelY)"
                val repairedMotionName = if (holdSceneMotionPattern.containsMatchIn(subject.motionName)) {
                    inferredKind.name.lowercase()
                } else {
                    subject.motionName
                }
                return subject.copy(
                    x = startX,
                    y = travelY,
                    motionName = repairedMotionName,
                    direction = if (localDir > 0) "LEFT_TO_RIGHT" else "RIGHT_TO_LEFT",
                    holdAtEnd = wantsHold || subject.holdAtEnd == true,
                    keyframes = repairedKeys,
                )
            }

            // Direction already valid: still apply ground-contact seating and missing trailing hold if requested.
            var adjustedKeys = keys
            var adjustedY = subject.y
            if (snapFloor && restY != null && keys.all { abs(it.y - keys.first().y) < 0.02f }) {
                adjustedY = restY
                adjustedKeys = adjustedKeys.map { it.copy(y = restY) }
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: seated onto floor y=${subject.y} -> $restY"
            }
            if (wantsHold && adjustedKeys.size == 2) {
                val first = adjustedKeys.first()
                val last = adjustedKeys.last()
                adjustedKeys = listOf(
                    first.copy(progress = 0f),
                    last.copy(progress = 0.8f),
                    last.copy(progress = 1f),
                )
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: added trailing stop/hold beat at progress 0.8..1.0"
            }
            return subject.copy(y = adjustedY, keyframes = adjustedKeys, holdAtEnd = wantsHold || subject.holdAtEnd == true)
        }

        // A bounce is a vertical arc by default. Replace contradictory or underspecified
        // model keyframes with a deterministic one-bounce trajectory and keep X fixed.
        if (inferredKind == MotionKind.BOUNCE && (scriptDirection == 0 || scriptForbidsHorizontal)) {
            val keys = subject.keyframes
            val xSpan = if (keys.isEmpty()) 0f else keys.maxOf { it.x } - keys.minOf { it.x }
            val ySpan = if (keys.isEmpty()) 0f else keys.maxOf { it.y } - keys.minOf { it.y }
            if (keys.size < 4 || xSpan > 0.02f || ySpan < 0.05f) {
                val targetY = restY ?: 0.72f
                val startsOnGround = Regex(
                    """\b(sit|sits|sitting|rest|rests|resting|start|starts|begin|begins)\b[\s\S]{0,40}\b(on|at)\b[\s\S]{0,20}\b(floor|ground)\b""",
                    RegexOption.IGNORE_CASE,
                ).containsMatchIn(script)
                val startY = if (startsOnGround) {
                    targetY
                } else {
                    min(subject.y, 0.22f).coerceIn(0.10f, max(0.12f, targetY - 0.15f))
                }
                val apexY = (targetY - max(0.16f, subject.height * 1.25f)).coerceAtLeast(0.08f)
                val bounceX = subject.x.coerceIn(0.08f, 0.92f)
                fun bounceKey(progress: Float, y: Float, scaleX: Float = 1f, scaleY: Float = 1f) =
                    AnimationSceneCardKeyframe(progress, bounceX, y, 0f, scaleX, scaleY)
                val repairedKeys = if (startsOnGround) {
                    listOf(
                        bounceKey(0f, targetY),
                        bounceKey(0.12f, targetY, 1.10f, 0.90f),
                        bounceKey(0.48f, apexY, 0.96f, 1.04f),
                        bounceKey(0.88f, targetY),
                        bounceKey(0.90f, targetY, 1.06f, 0.94f),
                        bounceKey(0.94f, targetY),
                        bounceKey(1f, targetY),
                    )
                } else {
                    listOf(
                        bounceKey(0f, startY),
                        bounceKey(0.38f, targetY),
                        bounceKey(0.42f, targetY, 1.20f, 0.80f),
                        bounceKey(0.65f, apexY, 0.96f, 1.04f),
                        bounceKey(0.88f, targetY),
                        bounceKey(0.92f, targetY, 1.08f, 0.92f),
                        bounceKey(0.94f, targetY),
                        bounceKey(1f, targetY),
                    )
                }
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: replaced conflicting model keyframes with a vertical one-bounce arc; horizontal position held at ${bounceX}"
                return subject.copy(
                    x = bounceX,
                    y = startY,
                    motionName = "bounce",
                    direction = "STATIONARY",
                    easing = "EASE_IN_OUT",
                    holdAtEnd = true,
                    keyframes = repairedKeys,
                )
            }
        }

        // Vertical fall / bounce repair when static or missing keyframes.
        if (inferredKind in setOf(MotionKind.FALL, MotionKind.BOUNCE) || downwardPattern.containsMatchIn(combinedMotionText)) {
            val keys = subject.keyframes
            val staticY = keys.size < 2 || abs(keys.last().y - keys.first().y) < 0.05f
            if (staticY) {
                val targetY = restY ?: 0.72f
                val startY = min(subject.y, 0.22f).coerceIn(0.10f, max(0.12f, targetY - 0.15f))
                val repairedKeys = listOf(
                    AnimationSceneCardKeyframe(0f, subject.x, startY, 0f, 1f, 1f),
                    AnimationSceneCardKeyframe(1f, subject.x, targetY, 0f, 1f, 1f),
                )
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: repaired vertical $inferredKind ($startY -> $targetY)"
                return subject.copy(
                    y = startY,
                    motionName = inferredKind.name.lowercase(),
                    holdAtEnd = wantsHold || inferredKind == MotionKind.BOUNCE,
                    keyframes = repairedKeys,
                )
            }
        }

        // Upward rise repair when static or missing keyframes.
        if (upwardPattern.containsMatchIn(combinedMotionText)) {
            val keys = subject.keyframes
            val staticY = keys.size < 2 || abs(keys.last().y - keys.first().y) < 0.05f
            if (staticY) {
                val startY = restY ?: max(subject.y, 0.72f).coerceIn(0.45f, 0.88f)
                val endY = 0.22f
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: repaired upward rise ($startY -> $endY)"
                return subject.copy(
                    y = startY,
                    keyframes = listOf(
                        AnimationSceneCardKeyframe(0f, subject.x, startY, 0f, 1f, 1f),
                        AnimationSceneCardKeyframe(1f, subject.x, endY, 0f, 1f, 1f),
                    ),
                )
            }
        }

        // Rotation repair when static rotation keyframes.
        if (inferredKind == MotionKind.ROTATE) {
            val keys = subject.keyframes
            val staticRot = keys.size < 2 || abs(keys.last().rotationDegrees - keys.first().rotationDegrees) < 1f
            if (staticRot) {
                val ccw = Regex("""\b(counter[\s-]?clockwise|anticlockwise|ccw)\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(combinedMotionText)
                val endRot = if (ccw) -360f else 360f
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: repaired rotation (0 -> $endRot deg)"
                return subject.copy(
                    keyframes = listOf(
                        AnimationSceneCardKeyframe(0f, subject.x, subject.y, 0f, 1f, 1f),
                        AnimationSceneCardKeyframe(1f, subject.x, subject.y, endRot, 1f, 1f),
                    ),
                )
            }
        }

        // Scale repair when static scale keyframes.
        if (inferredKind == MotionKind.SCALE) {
            val keys = subject.keyframes
            val staticScale = keys.size < 2 ||
                (abs(keys.last().scaleX - keys.first().scaleX) < 0.02f && abs(keys.last().scaleY - keys.first().scaleY) < 0.02f)
            if (staticScale) {
                val shrink = Regex("""\b(shrink|shrinks|shrinking|smaller|contract)\b""", RegexOption.IGNORE_CASE)
                    .containsMatchIn(combinedMotionText)
                val targetScale = if (shrink) 0.55f else 1.45f
                repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: repaired scale (1.0 -> $targetScale)"
                return subject.copy(
                    keyframes = listOf(
                        AnimationSceneCardKeyframe(0f, subject.x, subject.y, 0f, 1f, 1f),
                        AnimationSceneCardKeyframe(1f, subject.x, subject.y, 0f, targetScale, targetScale),
                    ),
                )
            }
        }

        // Clamp model-invented horizontal drift on non-bounce in-place actions (e.g. jump, fall, wave, grow, rotate, scale)
        // whenever no horizontal direction was requested or the script explicitly forbids horizontal travel.
        val clampInPlaceX = scriptForbidsHorizontal ||
            (contract.forbidHorizontalWhenUnqualified && scriptDirection == 0 && localDir == 0)
        val rawXSpan = if (subject.keyframes.size >= 2) {
            subject.keyframes.maxOf { it.x } - subject.keyframes.minOf { it.x }
        } else {
            0f
        }
        var working = subject
        if (clampInPlaceX && rawXSpan > 0.02f) {
            val lockedX = subject.x.coerceIn(0.08f, 0.92f)
            working = working.copy(
                x = lockedX,
                direction = "STATIONARY",
                keyframes = working.keyframes.map { it.copy(x = lockedX) },
            )
            repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: clamped unintended horizontal drift (span=${"%.3f".format(rawXSpan)}) to fixed x=$lockedX for in-place $inferredKind"
        }

        // Otherwise ground-snap if floating on a floor-grounded non-falling action (e.g. jump in place).
        if (snapFloor && restY != null) {
            val nextKeys = if (working.keyframes.isEmpty()) {
                emptyList()
            } else {
                working.keyframes.map { it.copy(y = restY) }
            }
            repairs += "subject '${subject.id}' scene ${sceneIndex + 1}: seated onto floor y=${working.y} -> $restY"
            return working.copy(y = restY, keyframes = nextKeys)
        }

        return working
    }

    private fun shouldSnapToGround(subject: AnimationSceneCardSubject, groundY: Float): Boolean {
        val restY = computeRestY(subject, groundY)
        return abs(subject.y - restY) > 0.06f
    }

    private fun computeRestY(subject: AnimationSceneCardSubject, groundY: Float): Float {
        val bottomLocal = SubjectConstructorRegistry.bottomLocalYFor(subject.shape)
        val halfBelow = (bottomLocal - 0.5f) * subject.height
        return (groundY - halfBelow).coerceIn(0.10f, 0.92f)
    }

    private fun isStaticKeyframes(keys: List<AnimationSceneCardKeyframe>): Boolean {
        if (keys.size < 2) return true
        val first = keys.first()
        return keys.all {
            abs(it.x - first.x) < 0.01f &&
                abs(it.y - first.y) < 0.01f &&
                abs(it.rotationDegrees - first.rotationDegrees) < 0.5f &&
                abs(it.scaleX - first.scaleX) < 0.01f &&
                abs(it.scaleY - first.scaleY) < 0.01f
        }
    }

    private fun matchFirstColor(text: String): ColorRole? =
        colorWordRules.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }?.second

    private fun matchSkyColor(text: String): ColorRole? {
        val lower = text.lowercase()
        return when {
            Regex("""\b(night|dark|midnight|black)\b""").containsMatchIn(lower) -> ColorRole.SHADOW
            Regex("""\b(sunset|orange|golden|yellow)\b""").containsMatchIn(lower) -> ColorRole.ACCENT
            Regex("""\b(white|blank|plain|cream)\b""").containsMatchIn(lower) -> ColorRole.HIGHLIGHT
            Regex("""\b(light[\s-]?gr[ae]y)\b""").containsMatchIn(lower) -> ColorRole.METAL
            Regex("""\b(dark[\s-]?gr[ae]y)\b""").containsMatchIn(lower) -> ColorRole.SHADOW
            Regex("""\b(blue|clear|day|bright)\b""").containsMatchIn(lower) -> ColorRole.SKY_BG
            Regex("""\b(grey|gray|overcast|cloudy)\b""").containsMatchIn(lower) -> ColorRole.STONE
            else -> matchFirstColor(text)
        }
    }

    private fun matchSubjectScopedColor(subject: AnimationSceneCardSubject, script: String): ColorRole? {
        val nouns = buildSet {
            addAll(
                subject.name.lowercase()
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 3 && it !in STOP_WORDS },
            )
            addAll(shapeKeywords(subject.shape))
        }
        if (nouns.isEmpty()) return null
        val nounAlternation = nouns.joinToString("|") { Regex.escape(it) }
        val phrasePattern = Regex(
            """\b([a-z-]+(?:\s+[a-z-]+){0,3})\s+(?:$nounAlternation)\b""",
            RegexOption.IGNORE_CASE,
        )
        for (match in phrasePattern.findAll(script)) {
            val prefix = match.groupValues[1]
            val found = matchFirstColor(prefix)
            if (found != null) return found
        }
        return null
    }

    private fun stripEnvironmentClauses(text: String): String {
        var cleaned = text
        cleaned = groundMentionPattern.replace(cleaned, " ")
        cleaned = skyMentionPattern.replace(cleaned, " ")
        return cleaned
    }

    private fun shapeKeywords(shape: AnimationSceneCardShape): List<String> = when (shape) {
        AnimationSceneCardShape.CIRCLE -> listOf("circle", "disc", "dot", "ring")
        AnimationSceneCardShape.RECTANGLE -> listOf("rectangle", "rectangular", "box", "block", "bar", "crate", "square", "brick")
        AnimationSceneCardShape.ROUNDED_RECTANGLE -> listOf("rectangle", "box", "card", "pill", "capsule", "button")
        AnimationSceneCardShape.TRIANGLE -> listOf("triangle", "wedge", "pyramid", "cone")
        AnimationSceneCardShape.ELLIPSE -> listOf("ellipse", "oval", "egg")
        AnimationSceneCardShape.LINE -> listOf("line", "bar", "stick", "rod")
        AnimationSceneCardShape.CURVE -> listOf("curve", "wave", "ribbon")
        AnimationSceneCardShape.ARC -> listOf("arc", "arch", "rainbow")
        AnimationSceneCardShape.PATH -> listOf("path", "trail", "contour")
        AnimationSceneCardShape.POLYGON -> listOf("polygon", "pentagon", "hexagon", "octagon", "diamond", "star")
        AnimationSceneCardShape.BALL -> listOf("ball", "sphere", "orb")
        AnimationSceneCardShape.BOX -> listOf("box", "crate", "cube", "package", "parcel", "block", "rectangle")
        AnimationSceneCardShape.HUMAN -> listOf("person", "human", "character", "boy", "girl", "man", "woman", "figure")
        AnimationSceneCardShape.ANIMAL -> listOf("animal", "cat", "dog", "fox", "pet", "rabbit", "bunny", "wolf", "horse", "bird", "fish", "butterfly", "moth")
        AnimationSceneCardShape.TREE -> listOf("tree", "pine", "oak", "sapling")
        AnimationSceneCardShape.VEHICLE -> listOf("car", "truck", "bus", "van", "vehicle", "rocket")
        AnimationSceneCardShape.FURNITURE -> listOf("table", "chair", "desk", "bench", "stool", "sofa", "couch")
        AnimationSceneCardShape.ENVIRONMENT_OBJECT -> listOf("cloud", "sun", "moon", "rock", "stone", "mountain", "hill", "house", "building", "roof", "door", "window", "road", "flower", "leaf", "rain", "water", "pond", "river", "branch", "spark")
        AnimationSceneCardShape.COMPOSITE -> listOf("object", "item", "prop", "composite")
    }

    private fun extractExplicitDurationSeconds(script: String, fps: Int?): Float? {
        durationSecPattern.find(script)?.groupValues?.getOrNull(1)?.toFloatOrNull()?.let { sec ->
            if (sec.isFinite() && sec in 0.5f..30f) return sec
        }
        if (fps != null && fps in 1..60) {
            durationFramePattern.find(script)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { frames ->
                val sec = frames.toFloat() / fps.toFloat()
                if (sec.isFinite() && sec in 0.5f..30f) return sec
            }
        }
        return null
    }

    private val STOP_WORDS = setOf(
        "the", "and", "with", "from", "that", "this", "simple", "small", "large", "big", "solid",
        "red", "blue", "green", "grey", "gray", "brown", "yellow", "orange", "white", "black",
    )
}

/**
 * Converts compact scene cards into the editor-independent [AnimationProductionPlan] contract.
 * Geometry is created locally via [SubjectConstructorRegistry] and motion via [MotionGeneratorRegistry].
 */
object AnimationSceneCardPlanAssembler {
    private const val MAX_PROJECT_FRAMES = 10_000

    fun assemble(
        card: AnimationSceneCard,
        fps: Int,
        stage: AnimationStage,
    ): AnimationProductionPlan {
        require(fps in 1..60) { "FPS must be between 1 and 60." }
        require(stage.widthPx in 1..8192 && stage.heightPx in 1..8192) {
            "Stage dimensions must be between 1 and 8192 pixels."
        }
        require(card.schemaVersion == 1) { "Unsupported scene-card schema version: ${card.schemaVersion}" }
        require(card.scenes.isNotEmpty()) { "The scene card contains no scenes." }
        require(card.unsupportedSubjects.isEmpty()) {
            "These subjects are not yet supported by the current local drawing constructors: " +
                card.unsupportedSubjects.joinToString(", ") +
                ". Sflip will not replace them with unrelated placeholder shapes."
        }

        val sceneFrameCounts = card.scenes.map { (it.durationSeconds * fps).roundToInt().coerceAtLeast(2) }
        val totalFrames = sceneFrameCounts.sum()
        require(totalFrames in 1..MAX_PROJECT_FRAMES) {
            "The scene card exceeds the $MAX_PROJECT_FRAMES-frame phone production limit."
        }

        val subjectsById = linkedMapOf<String, AnimationSubjectPlan>()
        val geometryMetaById = linkedMapOf<String, Pair<Float, List<String>>>()
        val scenes = mutableListOf<AnimationScenePlan>()
        val shots = mutableListOf<AnimationShotPlan>()
        val actions = mutableListOf<AnimationActionPlan>()
        var sceneStart = 0

        card.scenes.forEachIndexed { sceneIndex, scene ->
            val frameCount = sceneFrameCounts[sceneIndex]
            val sceneEnd = sceneStart + frameCount
            val sceneId = "scene_${sceneIndex + 1}"
            val backgroundId = "scene_bg_${sceneIndex + 1}"
            subjectsById[backgroundId] = createBackgroundSubject(backgroundId, scene)
            val visibleSubjectIds = mutableListOf(backgroundId)

            val resolvedSubjects = resolveSpatialRelations(scene.subjects, scene.relations, scene.background.groundY)
            resolvedSubjects.forEachIndexed { subjectIndex, subject ->
                val existing = subjectsById[subject.id]
                val productionSubject = if (existing != null) {
                    existing
                } else {
                    val constructed = SubjectConstructorRegistry.construct(subject, stage)
                    geometryMetaById[subject.id] = constructed.bottomLocalY to constructed.secondaryJointIds
                    SubjectConstructorRegistry.buildSubjectPlan(subject, subjectIndex, stage).also {
                        subjectsById[subject.id] = it
                    }
                }
                visibleSubjectIds += subject.id
                val blueprint = requireNotNull(productionSubject.drawingBlueprint)
                val (bottomLocalY, secondaryJointIds) = geometryMetaById[subject.id]
                    ?: (SubjectConstructorRegistry.bottomLocalYFor(subject.shape) to emptyList())
                val keyPoses = MotionGeneratorRegistry.buildSubjectKeyPoses(
                    subject = subject,
                    blueprint = blueprint,
                    sceneStartFrame = sceneStart,
                    frameCount = frameCount,
                    fps = fps,
                    groundY = scene.background.groundColor?.let { scene.background.groundY },
                    stage = stage,
                    bottomLocalY = bottomLocalY,
                    secondaryJointIds = secondaryJointIds,
                ).let { poses ->
                    // A happy animal (or "wags its tail") wags whenever its stride is not already swinging the tail.
                    val wags = subject.shape == AnimationSceneCardShape.ANIMAL &&
                        (subject.expression == "happy" || Regex("""\bwag(s|ging)?\b""", RegexOption.IGNORE_CASE).containsMatchIn(scene.description))
                    if (wags) MotionGeneratorRegistry.withTailWag(poses, blueprint) else poses
                }.let { poses ->
                    // Eye contact: pupils turn toward the nearest other character in the shot.
                    val other = scene.subjects.filter { it.id != subject.id && it.shape in setOf(AnimationSceneCardShape.HUMAN, AnimationSceneCardShape.ANIMAL) }
                        .minByOrNull { abs(it.x - subject.x) }
                    if (other == null || blueprint.joints.none { it.id == "gaze" } || abs(other.x - subject.x) < 0.01f) poses
                    else MotionGeneratorRegistry.withGaze(poses, if (other.x > subject.x) 1f else -1f)
                }
                actions += AnimationActionPlan(
                    id = "action_${sceneIndex + 1}_${subject.id}",
                    sceneId = sceneId,
                    subjectId = subject.id,
                    startFrame = sceneStart,
                    endFrameExclusive = sceneEnd,
                    actionName = subject.motionName,
                    motionIntent = subject.motionIntent,
                    method = AnimationMethod.FRAME_BY_FRAME,
                    keyPoses = keyPoses,
                )
            }

            // Apply temporary parent-child attachment constraints (pick-up / carry / place).
            scene.attachments.forEach { constraint ->
                val parentIdx = actions.indexOfLast { it.sceneId == sceneId && it.subjectId == constraint.parentId }
                val childIdx = actions.indexOfLast { it.sceneId == sceneId && it.subjectId == constraint.childId }
                val parentBp = subjectsById[constraint.parentId]?.drawingBlueprint
                val childBp = subjectsById[constraint.childId]?.drawingBlueprint
                if (parentIdx >= 0 && childIdx >= 0 && parentBp != null && childBp != null) {
                    val parentAction = actions[parentIdx]
                    val childAction = actions[childIdx]
                    val attachedPoses = MotionGeneratorRegistry.applyAttachmentConstraint(
                        childPoses = childAction.keyPoses,
                        childBlueprint = childBp,
                        parentPoses = parentAction.keyPoses,
                        parentBlueprint = parentBp,
                        constraint = constraint,
                        sceneStartFrame = sceneStart,
                        frameCount = frameCount,
                    )
                    actions[childIdx] = childAction.copy(keyPoses = attachedPoses)
                }
            }

            scenes += AnimationScenePlan(
                id = sceneId,
                title = scene.title,
                startFrame = sceneStart,
                endFrameExclusive = sceneEnd,
                subjectIds = visibleSubjectIds,
                spatialRelations = scene.relations.map { relation -> AnimationSpatialRelationPlan(relation.subjectId, relation.targetId, relation.relation.name) },
            )
            shots += AnimationShotPlan(
                id = "shot_${sceneIndex + 1}",
                sceneId = sceneId,
                startFrame = sceneStart,
                endFrameExclusive = sceneEnd,
                description = scene.description.ifBlank { scene.title },
                cameraIntent = scene.cameraIntent?.takeIf { it.isNotBlank() } ?: "fixed camera",
                cameraKeyframes = scene.cameraKeyframes.map { key -> AnimationCameraKeyframePlan(key.progress, key.panX, key.panY, key.zoom) },
            )
            sceneStart = sceneEnd
        }

        require(subjectsById.size <= 128) {
            "The scene card contains more than 128 editable subjects/backgrounds. Split the script into smaller projects."
        }
        val plan = AnimationProductionPlan(
            id = "scene_card_plan",
            name = card.title,
            fps = fps,
            stage = stage,
            totalFrames = totalFrames,
            scenes = scenes,
            shots = shots,
            subjects = subjectsById.values.toList(),
            actions = actions,
        )
        AnimationProductionPlanValidator.requireValid(plan)
        return plan
    }

    private fun resolveSpatialRelations(subjects: List<AnimationSceneCardSubject>, relations: List<SceneGraphRelation>, groundY: Float): List<AnimationSceneCardSubject> {
        if (relations.isEmpty()) return subjects
        require(relations.groupBy { it.subjectId }.values.all { it.size == 1 }) {
            "Each subject may have only one static spatial placement constraint in a scene."
        }
        val byId = subjects.associateBy { it.id }.toMutableMap()
        val pending = relations.toMutableList()
        while (pending.isNotEmpty()) {
            // Resolve targets first so chained relations do not depend on model JSON ordering.
            val ready = pending.filter { relation -> pending.none { it.subjectId == relation.targetId } }
            require(ready.isNotEmpty()) { "Spatial relations contain a dependency cycle." }
            ready.forEach { relation ->
                val subject = byId[relation.subjectId] ?: error("Missing relation subject: ${relation.subjectId}")
                val target = byId[relation.targetId] ?: error("Missing relation target: ${relation.targetId}")
                val placement = SpatialLayoutSolver.resolve(subject.shape, subject.width, subject.height, target, relation.relation, groundY)
                val deltaX = placement.x - subject.x
                val deltaY = placement.y - subject.y
                // Preserve the constraint across explicit motion instead of only moving the bind pose.
                val shifted = subject.copy(
                    x = placement.x,
                    y = placement.y,
                    keyframes = subject.keyframes.map { key -> key.copy(x = (key.x + deltaX).coerceIn(0f, 1f), y = (key.y + deltaY).coerceIn(0f, 1f)) },
                    actions = subject.actions.map { action ->
                        action.copy(
                            fromX = action.fromX?.let { (it + deltaX).coerceIn(0f, 1f) },
                            fromY = action.fromY?.let { (it + deltaY).coerceIn(0f, 1f) },
                            toX = action.toX?.let { (it + deltaX).coerceIn(0f, 1f) },
                            toY = action.toY?.let { (it + deltaY).coerceIn(0f, 1f) },
                            waypoints = action.waypoints.map { point -> point.copy(x = (point.x + deltaX).coerceIn(0f, 1f), y = (point.y + deltaY).coerceIn(0f, 1f)) },
                        )
                    },
                    depthPlane = placement.suggestedDepthPlane?.name ?: subject.depthPlane,
                )
                byId[subject.id] = shifted
            }
            pending.removeAll(ready.toSet())
        }
        return subjects.map { byId.getValue(it.id) }
    }
    internal val stormWords = Regex("""\b(rain|rains|raining|rainy|storm|storms|stormy|thunder|thunderstorm|overcast|cloudy|drizzle)\b""", RegexOption.IGNORE_CASE)
    internal val indoorWords = Regex("""\b(room|kitchen|bedroom|classroom|indoors?|inside|hall(?:way)?|office|living\s+room|library)\b""", RegexOption.IGNORE_CASE)
    internal val sandWords = Regex("""\b(beach|desert|sand|sandy|dunes?|shore|seaside|egypt|egyptian|pyramids?|sphinx|sahara|nile|oasis)\b""", RegexOption.IGNORE_CASE)
    internal val underworldWords = Regex("""\b(underworld|tartarus|styx|netherworld|duat|helheim)\b""", RegexOption.IGNORE_CASE)

    /**
     * Rich, deterministic depth for the scene backdrop: outdoors gets far hills (atmospheric),
     * a near hedge line, clouds and grass tufts; indoors gets a wall panel, window, picture and
     * floorboards. Static parts only, so held background cels stay identical across frames.
     */
    internal fun environmentDepthParts(scene: AnimationSceneCardScene, groundY: Float, startDepth: Int): List<AnimationDrawingPartPlan> {
        val parts = mutableListOf<AnimationDrawingPartPlan>()
        var depth = startDepth
        fun add(id: String, points: List<AnimationDrawingPoint>, fill: ColorRole?, stroke: ColorRole, closed: Boolean = true, smooth: Boolean = false) {
            parts += AnimationDrawingPartPlan(
                id = id,
                jointId = "root",
                points = points,
                closed = closed,
                strokeRole = stroke,
                fillRole = fill,
                fillSeed = if (fill != null) AnimationDrawingPoint(points.map { it.x }.average().toFloat(), points.map { it.y }.average().toFloat()) else null,
                depthOrder = depth++,
                smooth = smooth,
            )
        }
        fun ridgeY(x: Float, base: Float, amp: Float, freq: Float, phase: Float): Float {
            val wave = sin(x * 6.2832f * freq + phase) * 0.6f + sin(x * 6.2832f * freq * 2.3f + phase * 1.7f) * 0.4f
            return (groundY - base - amp * wave).coerceIn(0.02f, groundY)
        }
        fun ridge(id: String, base: Float, amp: Float, freq: Float, phase: Float, fill: ColorRole) {
            val top = (0..32).map { i -> AnimationDrawingPoint(i / 32f, ridgeY(i / 32f, base, amp, freq, phase)) }
            add(id, top + AnimationDrawingPoint(1f, groundY) + AnimationDrawingPoint(0f, groundY) + top.first(), fill, fill)
        }
        fun rect(id: String, l: Float, t: Float, r: Float, b: Float, fill: ColorRole) = add(id, SubjectConstructorRegistry.rectanglePoints(l, t, r, b), fill, ColorRole.OUTLINE)
        // Bottom of a far landmark spanning l..r: the lowest far-hill point under it, so it never floats.
        fun onHills(l: Float, r: Float) = listOf(l, (l + r) / 2f, r).maxOf { ridgeY(it, 0.10f, 0.045f, 1.3f, 0.6f) } + 0.01f
        val text = "${scene.title} ${scene.description}"
        if (indoorWords.containsMatchIn(text)) {
            val panelTop = (groundY - 0.15f).coerceAtLeast(0.1f)
            add("wall_panel", SubjectConstructorRegistry.rectanglePoints(0f, panelTop, 1f, groundY), ColorRole.WOOD, ColorRole.OUTLINE)
            add("window_frame", SubjectConstructorRegistry.rectanglePoints(0.64f, 0.14f, 0.86f, 0.44f), ColorRole.WOOD, ColorRole.OUTLINE)
            add("window_glass", SubjectConstructorRegistry.rectanglePoints(0.655f, 0.155f, 0.845f, 0.425f), ColorRole.SKY_BG, ColorRole.OUTLINE)
            add("window_mullion", listOf(AnimationDrawingPoint(0.75f, 0.155f), AnimationDrawingPoint(0.75f, 0.425f)), null, ColorRole.WOOD, closed = false)
            add("picture_frame", SubjectConstructorRegistry.rectanglePoints(0.14f, 0.18f, 0.29f, 0.36f), ColorRole.WOOD, ColorRole.OUTLINE)
            add("picture_canvas", SubjectConstructorRegistry.rectanglePoints(0.155f, 0.195f, 0.275f, 0.345f), ColorRole.FOLIAGE, ColorRole.OUTLINE)
            (1..3).forEach { k ->
                val y = groundY + (1f - groundY) * k / 4f
                add("floorboard_$k", listOf(AnimationDrawingPoint(0f, y), AnimationDrawingPoint(1f, y)), null, ColorRole.WOOD, closed = false)
            }
            // One furniture piece per room word, against the back wall on the left (the window stays clear).
            val r = SubjectConstructorRegistry::rectanglePoints
            when {
                Regex("""\bkitchen\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> {
                    add("counter", r(0.04f, groundY - 0.20f, 0.40f, groundY), ColorRole.WOOD, ColorRole.OUTLINE)
                    add("counter_top", r(0.03f, groundY - 0.22f, 0.41f, groundY - 0.20f), ColorRole.STONE, ColorRole.OUTLINE)
                }
                Regex("""\bbedroom\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> {
                    add("bed_frame", r(0.03f, groundY - 0.12f, 0.42f, groundY), ColorRole.WOOD, ColorRole.OUTLINE)
                    add("bed_blanket", r(0.08f, groundY - 0.15f, 0.42f, groundY - 0.07f), ColorRole.RED, ColorRole.OUTLINE)
                    add("pillow", SubjectConstructorRegistry.ellipsePoints(0.06f, groundY - 0.15f, 0.035f, 0.025f, 14), ColorRole.CLOUD, ColorRole.OUTLINE, smooth = true)
                }
                Regex("""\b(classroom|school)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) ->
                    add("blackboard", r(0.32f, 0.16f, 0.58f, 0.38f), ColorRole.SHADOW, ColorRole.WOOD)
                Regex("""\b(library|study)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) -> {
                    add("bookshelf", r(0.34f, 0.12f, 0.56f, groundY), ColorRole.WOOD, ColorRole.OUTLINE)
                    (0 until 3).forEach { k ->
                        val y = 0.16f + k * (groundY - 0.16f) / 3f
                        add("books_$k", r(0.36f, y, 0.54f, y + (groundY - 0.16f) / 3f - 0.03f), listOf(ColorRole.RED, ColorRole.FOLIAGE, ColorRole.ACCENT)[k], ColorRole.OUTLINE)
                    }
                }
            }
        } else {
            // Time of day from the story: night = moon and stars (no clouds); sunset/dawn = a low sun sinking behind the far hills.
            val night = Regex("""\b(night|midnight|moonlight|moonlit|starry)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            if (Regex("""\b(sunset|sunrise|dawn|dusk|evening)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) && !night) {
                add("low_sun", SubjectConstructorRegistry.ellipsePoints(0.24f, groundY - 0.10f, 0.07f, 0.07f, 20), ColorRole.HIGHLIGHT, ColorRole.HIGHLIGHT, smooth = true)
            }
            val underworld = underworldWords.containsMatchIn(text)
            if (Regex("""\b(mountains?|valley|alps|alpine|peaks?|highlands?|olympus)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                // Far range behind the hills: sharp peaks, each with a white snow cap.
                val peaks = listOf(0.12f to 0.30f, 0.34f to 0.36f, 0.58f to 0.27f, 0.82f to 0.33f)
                val base = groundY - 0.06f
                val outline = listOf(AnimationDrawingPoint(0f, base)) + peaks.flatMap { (x, h) ->
                    listOf(AnimationDrawingPoint(x, base - h), AnimationDrawingPoint(x + 0.11f, base - h * 0.45f))
                } + AnimationDrawingPoint(1f, base)
                add("mountain_range", outline + AnimationDrawingPoint(0f, base), ColorRole.STONE, ColorRole.STONE)
                peaks.forEachIndexed { i, _ ->
                    // Cap follows the real slopes: a fifth of the way down each side, with a dip between.
                    val peak = outline[1 + i * 2]
                    fun down(o: AnimationDrawingPoint) = AnimationDrawingPoint(peak.x + (o.x - peak.x) * 0.2f, peak.y + (o.y - peak.y) * 0.2f)
                    val l = down(outline[i * 2])
                    val rt = down(outline[2 + i * 2])
                    add("snow_cap_$i", listOf(peak, rt, AnimationDrawingPoint(peak.x, maxOf(l.y, rt.y) - 0.01f), l, peak), ColorRole.CLOUD, ColorRole.CLOUD)
                }
            }
            if (!night && !underworld && Regex("""\b(rainbows?|bifrost)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                // Six painted bands, feet hidden behind the far hills.
                val cx = 0.58f
                val cy = groundY - 0.06f
                listOf(ColorRole.RED, ColorRole.ACCENT, ColorRole.HIGHLIGHT, ColorRole.FOLIAGE, ColorRole.WATER, ColorRole.FABRIC).forEachIndexed { b, role ->
                    fun arc(r: Float) = (0..20).map { s -> val a = PI.toFloat() * s / 20f; AnimationDrawingPoint(cx - r * cos(a), cy - r * 1.6f * sin(a)) }
                    val outer = arc(0.34f - b * 0.016f)
                    add("rainbow_$b", outer + arc(0.324f - b * 0.016f).reversed() + outer.first(), role, role)
                }
            }
            if (underworld) {
                // Underworld: dark jagged rock spires instead of green hills, embers glowing on the ground.
                val top = (0..16).map { i -> AnimationDrawingPoint(i / 16f, groundY - if (i % 2 == 0) 0.05f else 0.15f + 0.03f * (i * 7 % 3)) }
                add("rock_spires", top + AnimationDrawingPoint(1f, groundY) + AnimationDrawingPoint(0f, groundY) + top.first(), ColorRole.STONE, ColorRole.STONE)
                listOf(0.12f, 0.33f, 0.58f, 0.79f, 0.93f).forEachIndexed { i, x ->
                    add("ember_$i", SubjectConstructorRegistry.ellipsePoints(x, groundY + (1f - groundY) * (0.3f + 0.15f * (i % 3)), 0.008f, 0.006f, 8), ColorRole.ACCENT, ColorRole.ACCENT, smooth = true)
                }
            } else {
                ridge("far_hills", base = 0.10f, amp = 0.045f, freq = 1.3f, phase = 0.6f, fill = ColorRole.DISTANT_HILL)
                // Far landmarks that set the story's world, standing on the hills.
                if (Regex("""\b(olympus|acropolis|parthenon|athens|greece|greek|agora|sparta)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                    val b = onHills(0.70f, 0.88f)
                    rect("far_temple_steps", 0.70f, b - 0.012f, 0.88f, b, ColorRole.CLOUD)
                    listOf(0.72f, 0.76f, 0.80f, 0.84f).forEachIndexed { i, x -> rect("far_column_$i", x, b - 0.07f, x + 0.015f, b - 0.012f, ColorRole.CLOUD) }
                    add("far_pediment", listOf(AnimationDrawingPoint(0.70f, b - 0.07f), AnimationDrawingPoint(0.79f, b - 0.11f), AnimationDrawingPoint(0.88f, b - 0.07f), AnimationDrawingPoint(0.70f, b - 0.07f)), ColorRole.CLOUD, ColorRole.OUTLINE)
                }
                if (Regex("""\b(asgard|valhalla)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                    val b = onHills(0.64f, 0.90f)
                    rect("golden_hall", 0.66f, b - 0.07f, 0.88f, b, ColorRole.WOOD)
                    add("golden_roof", listOf(AnimationDrawingPoint(0.64f, b - 0.07f), AnimationDrawingPoint(0.77f, b - 0.14f), AnimationDrawingPoint(0.90f, b - 0.07f), AnimationDrawingPoint(0.64f, b - 0.07f)), ColorRole.ACCENT, ColorRole.OUTLINE)
                }
                if (Regex("""\b(egypt|egyptian|pharaohs?|nile|sphinx|pyramids?|sahara)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                    listOf(Triple(0.06f, 0.20f, 0.12f), Triple(0.18f, 0.34f, 0.16f)).forEachIndexed { i, (l, r, h) ->
                        val b = onHills(l, r)
                        val apex = AnimationDrawingPoint((l + r) / 2f, b - h)
                        add("far_pyramid_$i", listOf(AnimationDrawingPoint(l, b), apex, AnimationDrawingPoint(r, b), AnimationDrawingPoint(l, b)), ColorRole.HIGHLIGHT, ColorRole.OUTLINE)
                        add("far_pyramid_shade_$i", listOf(apex, AnimationDrawingPoint(r, b), AnimationDrawingPoint(apex.x + (r - apex.x) * 0.3f, b), apex), ColorRole.ACCENT, ColorRole.OUTLINE)
                    }
                }
                if (Regex("""\bkingdoms?\b""", RegexOption.IGNORE_CASE).containsMatchIn(text) && !Regex("""\b(castles?|palaces?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                    val b = onHills(0.10f, 0.26f)
                    rect("far_castle_wall", 0.12f, b - 0.06f, 0.24f, b, ColorRole.STONE)
                    listOf(0.10f, 0.22f).forEachIndexed { i, x ->
                        rect("far_castle_tower_$i", x, b - 0.10f, x + 0.04f, b, ColorRole.STONE)
                        add("far_castle_roof_$i", listOf(AnimationDrawingPoint(x - 0.005f, b - 0.10f), AnimationDrawingPoint(x + 0.02f, b - 0.14f), AnimationDrawingPoint(x + 0.045f, b - 0.10f), AnimationDrawingPoint(x - 0.005f, b - 0.10f)), ColorRole.RED, ColorRole.OUTLINE)
                    }
                }
                if (Regex("""\b(villages?|towns?|hamlets?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                    listOf(0.58f, 0.68f, 0.78f).forEachIndexed { i, x ->
                        val b = onHills(x, x + 0.06f)
                        rect("far_house_$i", x, b - 0.04f, x + 0.06f, b, ColorRole.HIGHLIGHT)
                        add("far_house_roof_$i", listOf(AnimationDrawingPoint(x - 0.008f, b - 0.04f), AnimationDrawingPoint(x + 0.03f, b - 0.07f), AnimationDrawingPoint(x + 0.068f, b - 0.04f), AnimationDrawingPoint(x - 0.008f, b - 0.04f)), if (i % 2 == 0) ColorRole.RED else ColorRole.WOOD, ColorRole.OUTLINE)
                    }
                }
            }
            // Beach, desert, snow and the underworld have no green hedge or grass; a beach gets a strip of sea on the horizon.
            val bare = underworld || sandWords.containsMatchIn(text) || Regex("""\b(snowy|snowfield|arctic|antarctic|tundra|winter|icy)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            if (Regex("""\b(beach|shore|seaside)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                add("sea_band", SubjectConstructorRegistry.rectanglePoints(0f, groundY - 0.05f, 1f, groundY), ColorRole.WATER, ColorRole.WATER)
            }
            if (!bare) ridge("near_hedge", base = 0.035f, amp = 0.018f, freq = 3.2f, phase = 1.9f, fill = ColorRole.FOLIAGE)
            Regex("""\b(labyrinth|maze)\b""", RegexOption.IGNORE_CASE).find(text)?.let { m ->
                // Labyrinth: stone walls with a dark way in; a maze: hedge walls.
                val wall = if (m.value.lowercase() == "maze") ColorRole.FOLIAGE else ColorRole.STONE
                listOf(0.0f to 0.30f, 0.38f to 0.62f, 0.70f to 1.0f).forEachIndexed { i, (l, r) -> rect("maze_wall_$i", l, groundY - 0.10f, r, groundY + 0.03f, wall) }
                rect("maze_doorway", 0.47f, groundY - 0.07f, 0.53f, groundY + 0.03f, ColorRole.SHADOW)
            }
            if (Regex("""\b(ruins?|ruined)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                // Broken column stumps and a fallen block on the right.
                listOf(0.72f to 0.10f, 0.79f to 0.06f, 0.86f to 0.12f, 0.93f to 0.04f).forEachIndexed { i, (x, h) -> rect("ruin_column_$i", x, groundY + 0.02f - h, x + 0.03f, groundY + 0.02f, ColorRole.STONE) }
                rect("ruin_block", 0.62f, groundY - 0.01f, 0.69f, groundY + 0.03f, ColorRole.STONE)
            }
            if (night) {
                add("moon", SubjectConstructorRegistry.ellipsePoints(0.80f, 0.14f, 0.05f, 0.05f, 20), ColorRole.CLOUD, ColorRole.CLOUD, smooth = true)
                listOf(0.08f to 0.10f, 0.22f to 0.20f, 0.35f to 0.07f, 0.48f to 0.16f, 0.60f to 0.06f, 0.93f to 0.24f, 0.15f to 0.32f).forEachIndexed { i, (x, y) ->
                    add("star_$i", SubjectConstructorRegistry.ellipsePoints(x, y, 0.004f, 0.004f, 8), ColorRole.CLOUD, ColorRole.CLOUD, smooth = true)
                }
            }
            // Rain and storms: heavier, lower grey clouds (three banks instead of two white puffs).
            val storm = stormWords.containsMatchIn(text)
            val banks = if (storm) listOf(Triple(0.18f, 0.12f, 1.5f), Triple(0.52f, 0.08f, 1.3f), Triple(0.84f, 0.13f, 1.4f)) else listOf(Triple(0.20f, 0.13f, 1f), Triple(0.76f, 0.09f, 0.8f))
            val cloudRole = if (storm) ColorRole.SHADOW else ColorRole.CLOUD
            if (!night && !underworld) banks.forEachIndexed { c, (cx, cy, k) ->
                listOf(Triple(-0.045f, 0.012f, 0.05f), Triple(0f, -0.006f, 0.06f), Triple(0.05f, 0.012f, 0.045f)).forEachIndexed { i, (dx, dy, r) ->
                    add("cloud_${c}_$i", SubjectConstructorRegistry.ellipsePoints(cx + dx * k, (cy + dy * k).coerceAtLeast(0.03f), r * k, r * k * 0.55f, 18), cloudRole, cloudRole, smooth = true)
                }
            }
            if (!bare) (0 until 9).forEach { i ->
                val x = 0.06f + i * 0.11f + (if (i % 2 == 0) 0.02f else -0.015f)
                val y = groundY + (1f - groundY) * (0.45f + 0.35f * ((i * 37) % 10) / 10f)
                add("grass_tuft_$i", listOf(
                    AnimationDrawingPoint(x - 0.012f, y - 0.03f), AnimationDrawingPoint(x, y),
                    AnimationDrawingPoint(x + 0.004f, y - 0.04f), AnimationDrawingPoint(x + 0.008f, y),
                    AnimationDrawingPoint(x + 0.02f, y - 0.028f),
                ), null, ColorRole.FOLIAGE, closed = false)
            }
            if (!bare && !night && Regex("""\b(meadow|garden|park|field|spring|flowers?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                // Small flowers dotted through the near grass: a stem and a round painted head.
                (0 until 7).forEach { i ->
                    val x = 0.10f + i * 0.13f + (if (i % 2 == 0) -0.02f else 0.025f)
                    val y = groundY + (1f - groundY) * (0.30f + 0.5f * ((i * 53) % 10) / 10f)
                    add("flower_stem_$i", listOf(AnimationDrawingPoint(x, y), AnimationDrawingPoint(x + 0.003f, y - 0.035f)), null, ColorRole.FOLIAGE, closed = false)
                    add("flower_head_$i", SubjectConstructorRegistry.ellipsePoints(x + 0.003f, y - 0.04f, 0.011f, 0.011f, 10), listOf(ColorRole.RED, ColorRole.ACCENT, ColorRole.HIGHLIGHT)[i % 3], ColorRole.OUTLINE, smooth = true)
                }
            }
        }
        return parts
    }

    private fun createBackgroundSubject(
        id: String,
        scene: AnimationSceneCardScene,
    ): AnimationSubjectPlan {
        val groundColor = scene.background.groundColor
        val groundY = scene.background.groundY
        // Keep sky and ground non-overlapping when ground is present so fills never collide
        // and the bottom region is not rasterized twice per frame on mobile CPU.
        val skyBottom = if (groundColor != null) groundY else 1f
        val parts = mutableListOf(
            AnimationDrawingPartPlan(
                id = "sky",
                jointId = "root",
                points = SubjectConstructorRegistry.rectanglePoints(0f, 0f, 1f, skyBottom),
                closed = true,
                strokeRole = ColorRole.OUTLINE,
                fillRole = scene.background.skyColor,
                fillSeed = AnimationDrawingPoint(0.5f, (skyBottom * 0.5f).coerceIn(0.05f, 0.95f)),
                depthOrder = 0,
                smooth = false,
            ),
        )
        if (groundColor != null) {
            parts += AnimationDrawingPartPlan(
                id = "ground",
                jointId = "root",
                points = SubjectConstructorRegistry.rectanglePoints(0f, groundY, 1f, 1f),
                closed = true,
                strokeRole = ColorRole.OUTLINE,
                fillRole = groundColor,
                fillSeed = AnimationDrawingPoint(0.5f, ((groundY + 1f) * 0.5f).coerceIn(0.05f, 0.98f)),
                depthOrder = 1,
                smooth = false,
            )
        }
        if (groundColor != null) parts += environmentDepthParts(scene, groundY, startDepth = parts.size)
        return AnimationSubjectPlan(
            id = id,
            name = "${scene.title} background",
            kind = "environment",
            species = "scene background",
            visualIdentity = "A locally constructed scene background with a ${scene.background.skyColor.name} sky" +
                if (groundColor != null) " and a ${groundColor.name} ground." else ".",
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
            drawingOrder = 0,
            layerRole = AnimationDrawingLayerRole.BACKGROUND,
            continuityLocks = listOf("scene background", "environment colors"),
            drawingBlueprint = AnimationDrawingBlueprint(
                anchorX = 0.5f,
                anchorY = 0.5f,
                scaleX = 1f,
                scaleY = 1f,
                joints = listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)),
                parts = parts,
            ),
        )
    }
}

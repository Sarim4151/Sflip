package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationActionPlan
import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationDrawingJointPlan
import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationKeyPosePlan
import com.sarim.frameoverlay.model.AnimationMethod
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Compact semantic description emitted by the local model.
 *
 * The model describes story structure, subject identity, primitive construction intent and
 * motion beats. It does not emit vertex lists, raster artwork, assets or editor-specific data.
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
)

data class AnimationSceneCardBackground(
    val skyColor: ColorRole,
    val groundColor: ColorRole?,
    val groundY: Float,
)

enum class AnimationSceneCardShape { CIRCLE, RECTANGLE, TRIANGLE }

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
)

data class AnimationSceneCardKeyframe(
    val progress: Float,
    val x: Float,
    val y: Float,
    val rotationDegrees: Float,
    val scaleX: Float,
    val scaleY: Float,
)

/**
 * Strict parser for the small model-facing scene-card contract.
 * Unknown shapes and colors are errors: the app must not substitute unrelated placeholder art.
 */
object AnimationSceneCardParser {
    private const val SCHEMA_VERSION = 1
    private val SAFE_ID = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")

    fun decode(jsonText: String): AnimationSceneCard {
        val root = JSONObject(jsonText.trim())
        val version = root.optInt("schemaVersion", 0)
        require(version == SCHEMA_VERSION) { "Unsupported scene-card schema version: " + version }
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
                ?: throw IllegalArgumentException("Scene " + (sceneIndex + 1) + " is missing its background.")
            val background = AnimationSceneCardBackground(
                skyColor = parseColor(backgroundObject.optString("skyColor", "SKY_BG"), "background skyColor"),
                groundColor = backgroundObject.optNullableString("groundColor")?.let {
                    parseColor(it, "background groundColor")
                },
                groundY = backgroundObject.optDouble("groundY", 0.78).toFloat(),
            )
            val subjectArray = scene.optJSONArray("subjects")
                ?: throw IllegalArgumentException("Scene " + (sceneIndex + 1) + " is missing its subjects array.")
            require(subjectArray.length() in 1..32) {
                "Scene " + (sceneIndex + 1) + " must contain 1..32 subjects."
            }
            val subjects = (0 until subjectArray.length()).map { subjectIndex ->
                val subject = subjectArray.getJSONObject(subjectIndex)
                val id = requiredString(subject, "id")
                require(SAFE_ID.matches(id) && id.length <= 100) {
                    "Subject ID must use safe characters and be no longer than 100 characters: " + id
                }
                require(!id.startsWith("scene_bg_")) {
                    "Subject ID prefix 'scene_bg_' is reserved for generated scene backgrounds."
                }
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
                AnimationSceneCardSubject(
                    id = id,
                    name = requiredString(subject, "name"),
                    description = requiredString(subject, "description"),
                    shape = parseShape(requiredString(subject, "shape")),
                    color = parseColor(requiredString(subject, "color"), "subject color"),
                    x = subject.optDouble("x", Double.NaN).toFloat(),
                    y = subject.optDouble("y", Double.NaN).toFloat(),
                    width = subject.optDouble("width", Double.NaN).toFloat(),
                    height = subject.optDouble("height", Double.NaN).toFloat(),
                    motionName = subject.optString("motionName", "scene_motion").trim(),
                    motionIntent = subject.optString("motionIntent", "Follow the described scene action.").trim(),
                    keyframes = keyframes,
                ).also { validateSubject(it, sceneIndex, subjectIndex) }
            }
            require(subjects.map { it.id }.distinct().size == subjects.size) {
                "Scene " + (sceneIndex + 1) + " repeats a subject ID."
            }
            val duration = scene.optDouble("durationSeconds", Double.NaN).toFloat()
            require(duration.isFinite() && duration in 0.5f..30f) {
                "Scene " + (sceneIndex + 1) + " duration must be between 0.5 and 30 seconds."
            }
            require(background.groundY.isFinite() && background.groundY in 0.55f..0.95f) {
                "Scene " + (sceneIndex + 1) + " groundY must be between 0.55 and 0.95."
            }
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
            )
        }
        return AnimationSceneCard(version, title, scenes, unsupportedSubjects).also { validateStableSubjects(it) }
    }

    private fun validateSubject(subject: AnimationSceneCardSubject, sceneIndex: Int, subjectIndex: Int) {
        val label = "Scene " + (sceneIndex + 1) + " subject " + (subjectIndex + 1)
        require(subject.name.isNotBlank() && subject.description.isNotBlank()) {
            label + " needs a name and visual description."
        }
        require(subject.name.length <= 80 && subject.description.length <= 400) {
            label + " name or visual description is too long."
        }
        require(subject.motionName.length <= 80 && subject.motionIntent.length <= 400) {
            label + " motion description is too long."
        }
        require(subject.x.isFinite() && subject.x in 0.05f..0.95f &&
            subject.y.isFinite() && subject.y in 0.05f..0.95f
        ) { label + " position must be normalized to 0.05..0.95." }
        require(subject.width.isFinite() && subject.width in 0.02f..0.85f &&
            subject.height.isFinite() && subject.height in 0.02f..0.85f
        ) { label + " width and height must be normalized to 0.02..0.85." }
        require(subject.motionName.isNotBlank() && subject.motionIntent.isNotBlank()) {
            label + " motion description must not be blank."
        }
        if (subject.keyframes.isNotEmpty()) {
            require(subject.keyframes.size in 2..24) { label + " needs 2..24 keyframes for motion." }
            require(kotlin.math.abs(subject.keyframes.first().progress) < 0.0001f &&
                kotlin.math.abs(subject.keyframes.last().progress - 1f) < 0.0001f
            ) { label + " keyframes must begin at progress 0 and end at progress 1." }
            require(subject.keyframes.zipWithNext().all { (a, b) -> b.progress > a.progress }) {
                label + " keyframe progress values must be strictly increasing."
            }
        }
        subject.keyframes.forEach { key ->
            require(key.progress.isFinite() && key.progress in 0f..1f &&
                key.x.isFinite() && key.x in 0.05f..0.95f &&
                key.y.isFinite() && key.y in 0.05f..0.95f &&
                key.rotationDegrees.isFinite() &&
                key.scaleX.isFinite() && key.scaleX in 0.1f..4f &&
                key.scaleY.isFinite() && key.scaleY in 0.1f..4f
            ) { label + " contains an invalid keyframe." }
        }
    }

    private fun validateStableSubjects(card: AnimationSceneCard) {
        val identities = mutableMapOf<String, AnimationSceneCardSubject>()
        card.scenes.forEach { scene ->
            scene.subjects.forEach { subject ->
                val previous = identities.putIfAbsent(subject.id, subject)
                if (previous != null) {
                    require(previous.name == subject.name &&
                        previous.description == subject.description &&
                        previous.shape == subject.shape &&
                        previous.color == subject.color &&
                        previous.width == subject.width &&
                        previous.height == subject.height
                    ) {
                        "Recurring subject " + subject.id + " changes its visual identity between scenes."
                    }
                }
            }
        }
    }

    private fun parseShape(value: String): AnimationSceneCardShape =
        runCatching { AnimationSceneCardShape.valueOf(value.trim().uppercase()) }
            .getOrElse {
                throw IllegalArgumentException(
                    "Unsupported drawing shape '" + value + "'. Supported shapes: CIRCLE, RECTANGLE, TRIANGLE."
                )
            }

    private fun parseColor(value: String, field: String): ColorRole =
        runCatching { ColorRole.valueOf(value.trim().uppercase()) }
            .getOrElse {
                throw IllegalArgumentException(
                    "Unsupported " + field + " role '" + value + "'. Use a ColorRole supported by Sflip."
                )
            }

    private fun requiredString(objectValue: JSONObject, key: String): String =
        objectValue.optString(key, "").trim().also {
            require(it.isNotBlank()) { "Scene-card field '" + key + "' must not be blank." }
        }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).trim().takeIf { it.isNotBlank() }
}

/**
 * Repairs a narrow set of unambiguous semantic omissions using the user's original script.
 * The small local model remains responsible for scene structure; explicit color words and
 * a clearly stated left/right slide are deterministic constraints, not model guesses.
 */
object AnimationSceneCardScriptNormalizer {
    private val colorRules = listOf(
        Regex("\\bblue\\b", RegexOption.IGNORE_CASE) to ColorRole.WATER,
        Regex("\\bred\\b", RegexOption.IGNORE_CASE) to ColorRole.RED,
        Regex("\\bgreen\\b", RegexOption.IGNORE_CASE) to ColorRole.FOLIAGE,
        Regex("\\b(gray|grey)\\b", RegexOption.IGNORE_CASE) to ColorRole.STONE,
        Regex("\\bbrown\\b", RegexOption.IGNORE_CASE) to ColorRole.WOOD,
        Regex("\\b(yellow|orange)\\b", RegexOption.IGNORE_CASE) to ColorRole.ACCENT,
        Regex("\\bwhite\\b", RegexOption.IGNORE_CASE) to ColorRole.HIGHLIGHT,
        Regex("\\bblack\\b", RegexOption.IGNORE_CASE) to ColorRole.SHADOW,
    )

    fun normalize(card: AnimationSceneCard, script: String): AnimationSceneCard {
        val direction = when {
            Regex("\\bleft\\b[\\s\\S]*\\bright\\b", RegexOption.IGNORE_CASE).containsMatchIn(script) -> 1
            Regex("\\bright\\b[\\s\\S]*\\bleft\\b", RegexOption.IGNORE_CASE).containsMatchIn(script) -> -1
            else -> 0
        }
        val scenes = card.scenes.map { scene ->
            val subjects = scene.subjects.map { subject ->
                val appearance = subject.name + " " + subject.description
                val explicitColor = colorRules.firstOrNull { (pattern, _) -> pattern.containsMatchIn(appearance) }?.second
                val motionText = subject.motionName + " " + subject.motionIntent
                val isSlide = Regex("\\b(slide|sliding|move|moving|glide|gliding)\\b", RegexOption.IGNORE_CASE)
                    .containsMatchIn(motionText)
                val staticHorizontalKeys = subject.keyframes.size >= 2 &&
                    kotlin.math.abs(subject.keyframes.last().x - subject.keyframes.first().x) < 0.05f
                if (direction != 0 && isSlide && staticHorizontalKeys) {
                    val startX = if (direction > 0) 0.2f else 0.8f
                    val endX = if (direction > 0) 0.8f else 0.2f
                    val first = subject.keyframes.first()
                    val last = subject.keyframes.last()
                    subject.copy(
                        color = explicitColor ?: subject.color,
                        x = startX,
                        keyframes = listOf(
                            first.copy(progress = 0f, x = startX),
                            first.copy(progress = 0.8f, x = endX),
                            last.copy(progress = 1f, x = endX),
                        ),
                    )
                } else {
                    subject.copy(color = explicitColor ?: subject.color)
                }
            }
            scene.copy(subjects = subjects)
        }
        return card.copy(scenes = scenes)
    }
}

/**
 * Converts compact scene cards into the existing editor-independent production-plan contract.
 * Geometry is created locally by a small, explicit primitive constructor registry.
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
        require(card.schemaVersion == 1) { "Unsupported scene-card schema version: " + card.schemaVersion }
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
        val scenes = mutableListOf<AnimationScenePlan>()
        val shots = mutableListOf<AnimationShotPlan>()
        val actions = mutableListOf<AnimationActionPlan>()
        var sceneStart = 0

        card.scenes.forEachIndexed { sceneIndex, scene ->
            val frameCount = sceneFrameCounts[sceneIndex]
            val sceneEnd = sceneStart + frameCount
            val sceneId = "scene_" + (sceneIndex + 1)
            val backgroundId = "scene_bg_" + (sceneIndex + 1)
            subjectsById[backgroundId] = createBackgroundSubject(backgroundId, scene)
            val visibleSubjectIds = mutableListOf(backgroundId)

            scene.subjects.forEachIndexed { subjectIndex, subject ->
                val existing = subjectsById[subject.id]
                val productionSubject = existing ?: createSubject(subject, subjectIndex, stage).also {
                    subjectsById[subject.id] = it
                }
                visibleSubjectIds += subject.id
                val blueprint = requireNotNull(productionSubject.drawingBlueprint)
                val suppliedKeys = subject.keyframes.ifEmpty {
                    listOf(
                        AnimationSceneCardKeyframe(0f, subject.x, subject.y, 0f, 1f, 1f),
                        AnimationSceneCardKeyframe(1f, subject.x, subject.y, 0f, 1f, 1f),
                    )
                }
                val keyPoses = suppliedKeys.map { key ->
                    val frameOffset = (key.progress * (frameCount - 1)).roundToInt()
                    AnimationKeyPosePlan(
                        frameIndex = sceneStart + frameOffset,
                        description = subject.motionIntent,
                        jointTransforms = mapOf(
                            "root" to AnimationTransform2D(
                                x = (key.x - blueprint.anchorX) / blueprint.scaleX,
                                y = (key.y - blueprint.anchorY) / blueprint.scaleY,
                                rotationDegrees = key.rotationDegrees,
                                scaleX = key.scaleX,
                                scaleY = key.scaleY,
                            ),
                        ),
                    )
                }
                require(keyPoses.map { it.frameIndex }.distinct().size == keyPoses.size) {
                    "Subject " + subject.name + " has keyframes too close together for the selected scene duration and FPS."
                }
                actions += AnimationActionPlan(
                    id = "action_" + (sceneIndex + 1) + "_" + subject.id,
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

            scenes += AnimationScenePlan(
                id = sceneId,
                title = scene.title,
                startFrame = sceneStart,
                endFrameExclusive = sceneEnd,
                subjectIds = visibleSubjectIds,
            )
            shots += AnimationShotPlan(
                id = "shot_" + (sceneIndex + 1),
                sceneId = sceneId,
                startFrame = sceneStart,
                endFrameExclusive = sceneEnd,
                description = scene.description.ifBlank { scene.title },
                cameraIntent = "fixed camera",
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

    private fun createBackgroundSubject(
        id: String,
        scene: AnimationSceneCardScene,
    ): AnimationSubjectPlan {
        val parts = mutableListOf(
            AnimationDrawingPartPlan(
                id = "sky",
                jointId = "root",
                points = rectanglePoints(0f, 0f, 1f, 1f),
                closed = true,
                strokeRole = ColorRole.OUTLINE,
                fillRole = scene.background.skyColor,
                fillSeed = AnimationDrawingPoint(0.25f, 0.25f),
                depthOrder = 0,
            ),
        )
        scene.background.groundColor?.let { groundColor ->
            parts += AnimationDrawingPartPlan(
                id = "ground",
                jointId = "root",
                points = rectanglePoints(0f, scene.background.groundY, 1f, 1f),
                closed = true,
                strokeRole = ColorRole.OUTLINE,
                fillRole = groundColor,
                fillSeed = AnimationDrawingPoint(0.5f, (scene.background.groundY + 1f) / 2f),
                depthOrder = 1,
            )
        }
        return AnimationSubjectPlan(
            id = id,
            name = scene.title + " background",
            kind = "environment",
            species = "scene background",
            visualIdentity = "A locally constructed scene background with a " + scene.background.skyColor.name + " sky.",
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

    private fun createSubject(
        subject: AnimationSceneCardSubject,
        drawingOrder: Int,
        stage: AnimationStage,
    ): AnimationSubjectPlan {
        val width: Float
        val height: Float
        if (subject.shape == AnimationSceneCardShape.CIRCLE) {
            val diameterPx = minOf(subject.width * stage.widthPx, subject.height * stage.heightPx)
            width = diameterPx / stage.widthPx
            height = diameterPx / stage.heightPx
        } else {
            width = subject.width
            height = subject.height
        }
        val points = when (subject.shape) {
            AnimationSceneCardShape.CIRCLE -> (0..24).map { index ->
                val angle = 2f * PI.toFloat() * index / 24f
                AnimationDrawingPoint(0.5f + 0.46f * cos(angle), 0.5f + 0.46f * sin(angle))
            }
            AnimationSceneCardShape.RECTANGLE -> rectanglePoints(0.05f, 0.05f, 0.95f, 0.95f)
            AnimationSceneCardShape.TRIANGLE -> listOf(
                AnimationDrawingPoint(0.5f, 0.04f),
                AnimationDrawingPoint(0.96f, 0.94f),
                AnimationDrawingPoint(0.04f, 0.94f),
                AnimationDrawingPoint(0.5f, 0.04f),
            )
        }
        val blueprint = AnimationDrawingBlueprint(
            anchorX = subject.x,
            anchorY = subject.y,
            scaleX = width,
            scaleY = height,
            joints = listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)),
            parts = listOf(
                AnimationDrawingPartPlan(
                    id = "body",
                    jointId = "root",
                    points = points,
                    closed = true,
                    strokeRole = ColorRole.OUTLINE,
                    fillRole = subject.color,
                    fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                    depthOrder = 0,
                ),
            ),
        )
        return AnimationSubjectPlan(
            id = subject.id,
            name = subject.name,
            kind = subject.shape.name.lowercase(),
            species = subject.description,
            visualIdentity = subject.description,
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
            drawingOrder = drawingOrder + 1,
            layerRole = AnimationDrawingLayerRole.SUBJECT,
            continuityLocks = listOf(subject.shape.name, subject.color.name, subject.description),
            drawingBlueprint = blueprint,
        )
    }

    private fun rectanglePoints(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ): List<AnimationDrawingPoint> = listOf(
        AnimationDrawingPoint(left, top),
        AnimationDrawingPoint(right, top),
        AnimationDrawingPoint(right, bottom),
        AnimationDrawingPoint(left, bottom),
    )
}

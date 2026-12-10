package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.ColorRole
import kotlin.math.max
import kotlin.math.min

/** Explicit Z-depth layers inside a semantic scene graph for predictable occlusion/layer order. */
enum class DepthPlane(val layerRole: AnimationDrawingLayerRole, val orderBase: Int) {
    SKY(AnimationDrawingLayerRole.BACKGROUND, 0),
    FAR_BACKGROUND(AnimationDrawingLayerRole.BACKGROUND, 10),
    ENVIRONMENT(AnimationDrawingLayerRole.BACKGROUND, 20),
    MIDGROUND(AnimationDrawingLayerRole.SUBJECT, 0),
    SUBJECT(AnimationDrawingLayerRole.SUBJECT, 20),
    FOREGROUND(AnimationDrawingLayerRole.FOREGROUND, 0),
    EFFECT(AnimationDrawingLayerRole.EFFECT, 0);

    companion object {
        fun parseOrNull(raw: String?): DepthPlane? {
            if (raw.isNullOrBlank()) return null
            val key = raw.trim().uppercase().replace('-', '_').replace(' ', '_')
            return runCatching { valueOf(key) }.getOrNull()
        }
    }
}

/** Spatial relationships between two scene-graph entities. */
enum class SpatialRelation {
    ON,
    UNDER,
    BESIDE,
    LEFT_OF,
    RIGHT_OF,
    ABOVE,
    BEHIND,
    IN_FRONT_OF,
    TOWARD,
    FROM,
    INSIDE,
    WATCHES_FROM;

    companion object {
        fun parseOrNull(raw: String?): SpatialRelation? {
            if (raw.isNullOrBlank()) return null
            val key = raw.trim().uppercase().replace('-', '_').replace(' ', '_')
            return runCatching { valueOf(key) }.getOrNull()
        }
    }
}

/** Temporal ordering cues extracted from natural-language scripts. */
enum class TemporalRelation {
    BEFORE,
    AFTER,
    WHILE,
    DURING,
    THEN,
    SIMULTANEOUS,
    REPEATEDLY,
    SLOWLY,
    SUDDENLY,
    FINALLY,
}

/** Basic 2D camera directives representable in the semantic scene graph. */
enum class CameraIntentKind {
    FIXED,
    PAN_LEFT,
    PAN_RIGHT,
    ZOOM_IN,
    ZOOM_OUT,
    WIDE_SHOT,
    CLOSE_UP,
    FOLLOW,
    SHAKE,
    /** Sflip's own opening: starts a little close, then eases back to the full scene and holds. */
    OPENING;

    companion object {
        fun parseOrNull(raw: String?): CameraIntentKind? {
            if (raw.isNullOrBlank()) return null
            val lower = raw.trim().lowercase()
            return when {
                "opening" in lower -> OPENING
                "pan left" in lower || "pan_left" in lower -> PAN_LEFT
                "pan right" in lower || "pan_right" in lower -> PAN_RIGHT
                "zoom in" in lower || "zoom_in" in lower || "push in" in lower -> ZOOM_IN
                "zoom out" in lower || "zoom_out" in lower || "pull out" in lower || "pull back" in lower -> ZOOM_OUT
                "shake" in lower || "shaky" in lower -> SHAKE
                "follow" in lower || "track" in lower -> FOLLOW
                "fixed" in lower || "static" in lower || "locked" in lower -> FIXED
                "wide shot" in lower || "wide_shot" in lower || "establishing" in lower -> WIDE_SHOT
                "close up" in lower || "close-up" in lower || "close_up" in lower -> CLOSE_UP
                else -> runCatching { valueOf(lower.uppercase().replace('-', '_').replace(' ', '_')) }.getOrNull()
            }
        }
    }
}

/** Supported transition styles between consecutive multi-scene segments. */
enum class SceneTransitionKind {
    CUT,
    FADE,
    HOLD;

    companion object {
        fun parseOrNull(raw: String?): SceneTransitionKind? {
            if (raw.isNullOrBlank()) return null
            val key = raw.trim().uppercase().replace('-', '_').replace(' ', '_')
            return runCatching { valueOf(key) }.getOrNull()
        }
    }
}

/** Temporary parent-child attachment constraint for pick-up, carry and place interactions. */
data class AttachmentConstraint(
    val childId: String,
    val parentId: String,
    val jointId: String = "right_arm",
    val offsetX: Float = 0.04f,
    val offsetY: Float = -0.02f,
    val startProgress: Float = 0f,
    val endProgress: Float = 1f,
)

/** Keyframed 2D camera framing state applied with depth-weighted parallax during compilation. */
data class CameraShotKeyframe(
    val progress: Float,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val zoom: Float = 1f,
)

/** Lightweight semantic state snapshot attached to a character or prop. */
data class SubjectStateTag(
    val expression: String = "neutral",
    val facingLeft: Boolean = false,
    val attachedTo: String? = null,
)

/** Declarative shape transformation target interpolated smoothly across frames. */
data class MorphTargetSpec(
    val targetShape: AnimationSceneCardShape,
    val startProgress: Float = 0f,
    val endProgress: Float = 1f,
)

/** Supported deterministic 2D drawing style presets. */
enum class ArtStylePreset {
    FLAT_CARTOON,
    GEOMETRIC,
    OUTLINE_ONLY,
    HAND_DRAWN_SIMPLE,
}

/** Directed relationship edge inside a scene graph (e.g. `ball ON table`). */
data class SceneGraphRelation(
    val subjectId: String,
    val targetId: String,
    val relation: SpatialRelation,
)

/**
 * Reusable primitive component for compositional construction of novel/unknown subjects
 * without a dedicated named constructor (e.g. building a lamp, snowman, kite or mailbox
 * from positioned rectangles, circles, triangles, arcs and lines).
 */
data class SubjectComponentSpec(
    val id: String,
    val primitive: String,
    val color: ColorRole,
    val offsetX: Float = 0.5f,
    val offsetY: Float = 0.5f,
    val width: Float = 0.4f,
    val height: Float = 0.4f,
    val closed: Boolean = true,
    val smooth: Boolean? = null,
    val depthOrder: Int = 0,
    val sides: Int = 6,
    val strokeRole: ColorRole = ColorRole.OUTLINE,
    val filled: Boolean = true,
)

/** Explicit intentional appearance change recorded in continuity history. */
data class AppearanceChangeEvent(
    val sceneIndex: Int,
    val subjectId: String,
    val reason: String,
    val newColor: ColorRole? = null,
    val newStyleHint: String? = null,
)

/** Persistent identity record guaranteeing cross-scene subject consistency. */
data class CharacterContinuityRecord(
    val subjectId: String,
    val name: String,
    val shape: AnimationSceneCardShape,
    val color: ColorRole,
    val width: Float,
    val height: Float,
    val styleHint: String? = null,
    val approximationNote: String? = null,
    val lastKnownX: Float = 0.5f,
    val lastKnownY: Float = 0.5f,
    val appearanceChanges: List<AppearanceChangeEvent> = emptyList(),
)

/** Validates and summarizes recurring subject continuity across multi-scene cards. */
object ContinuityTracker {
    data class ContinuityReport(
        val records: List<CharacterContinuityRecord>,
        val driftWarnings: List<String>,
    )

    fun analyze(
        card: AnimationSceneCard,
        intentionalChanges: List<AppearanceChangeEvent> = emptyList(),
    ): ContinuityReport {
        val byId = LinkedHashMap<String, CharacterContinuityRecord>()
        val warnings = mutableListOf<String>()
        val changeMap = intentionalChanges.groupBy { it.sceneIndex to it.subjectId }

        card.scenes.forEachIndexed { sceneIndex, scene ->
            scene.subjects.forEach { subject ->
                val endX = subject.keyframes.lastOrNull()?.x ?: subject.x
                val endY = subject.keyframes.lastOrNull()?.y ?: subject.y
                val existing = byId[subject.id]
                if (existing == null) {
                    byId[subject.id] = CharacterContinuityRecord(
                        subjectId = subject.id,
                        name = subject.name,
                        shape = subject.shape,
                        color = subject.color,
                        width = subject.width,
                        height = subject.height,
                        styleHint = subject.styleHint,
                        approximationNote = subject.approximationNote,
                        lastKnownX = endX,
                        lastKnownY = endY,
                    )
                } else {
                    val allowed = changeMap[sceneIndex to subject.id].orEmpty()
                    val expectedColor = allowed.lastOrNull { it.newColor != null }?.newColor ?: existing.color
                    if (subject.color != expectedColor) {
                        warnings += "Scene ${sceneIndex + 1}: subject '${subject.id}' changed color ${existing.color} -> ${subject.color} without an explicit AppearanceChangeEvent."
                    }
                    if (subject.shape != existing.shape) {
                        warnings += "Scene ${sceneIndex + 1}: subject '${subject.id}' changed shape ${existing.shape} -> ${subject.shape}."
                    }
                    byId[subject.id] = existing.copy(
                        color = expectedColor,
                        lastKnownX = endX,
                        lastKnownY = endY,
                        appearanceChanges = existing.appearanceChanges + allowed,
                    )
                }
            }
        }
        return ContinuityReport(byId.values.toList(), warnings)
    }
}

/** Deterministic coordinate solver for spatial relationships between two subjects. */
object SpatialLayoutSolver {
    data class ResolvedPlacement(
        val x: Float,
        val y: Float,
        val suggestedDepthPlane: DepthPlane? = null,
    )

    fun resolve(
        subjectShape: AnimationSceneCardShape,
        subjectWidth: Float,
        subjectHeight: Float,
        target: AnimationSceneCardSubject,
        relation: SpatialRelation,
        groundY: Float,
    ): ResolvedPlacement {
        val subBottom = (SubjectConstructorRegistry.bottomLocalYFor(subjectShape) - 0.5f) * subjectHeight
        val subHalfW = subjectWidth * 0.45f
        val tgtHalfW = target.width * 0.45f
        val tgtTopY = target.y - target.height * topSurfaceOffset(target)
        val restY = (groundY - subBottom).coerceIn(0.10f, 0.92f)

        return when (relation) {
            SpatialRelation.ON -> ResolvedPlacement(
                x = target.x.coerceIn(0.08f, 0.92f),
                y = (tgtTopY - subBottom).coerceIn(0.08f, restY),
                suggestedDepthPlane = DepthPlane.SUBJECT,
            )
            SpatialRelation.UNDER -> ResolvedPlacement(
                x = target.x.coerceIn(0.08f, 0.92f),
                y = restY,
                suggestedDepthPlane = DepthPlane.MIDGROUND,
            )
            SpatialRelation.ABOVE -> ResolvedPlacement(
                x = target.x.coerceIn(0.08f, 0.92f),
                y = (tgtTopY - subBottom - 0.14f).coerceIn(0.08f, 0.75f),
            )
            SpatialRelation.LEFT_OF, SpatialRelation.TOWARD -> ResolvedPlacement(
                x = max(0.10f, target.x - tgtHalfW - subHalfW - 0.02f),
                y = restY,
            )
            SpatialRelation.RIGHT_OF, SpatialRelation.BESIDE -> {
                val preferLeft = target.x > 0.55f
                val px = if (preferLeft) {
                    max(0.10f, target.x - tgtHalfW - subHalfW - 0.02f)
                } else {
                    min(0.90f, target.x + tgtHalfW + subHalfW + 0.02f)
                }
                ResolvedPlacement(x = px, y = restY)
            }
            SpatialRelation.BEHIND -> ResolvedPlacement(
                x = target.x.coerceIn(0.08f, 0.92f),
                y = (restY - 0.02f).coerceIn(0.08f, 0.92f),
                suggestedDepthPlane = DepthPlane.MIDGROUND,
            )
            SpatialRelation.IN_FRONT_OF -> ResolvedPlacement(
                x = target.x.coerceIn(0.08f, 0.92f),
                y = restY,
                suggestedDepthPlane = DepthPlane.FOREGROUND,
            )
            SpatialRelation.FROM -> ResolvedPlacement(
                x = target.x.coerceIn(0.08f, 0.92f),
                y = (tgtTopY - subBottom).coerceIn(0.08f, restY),
            )
            SpatialRelation.INSIDE -> ResolvedPlacement(
                x = target.x.coerceIn(0.08f, 0.92f),
                y = restY,
                suggestedDepthPlane = DepthPlane.MIDGROUND,
            )
            SpatialRelation.WATCHES_FROM -> ResolvedPlacement(
                x = (if (target.x < 0.5f) 0.72f else 0.28f),
                y = restY,
                suggestedDepthPlane = DepthPlane.SUBJECT,
            )
        }
    }

    /** Normalized offset above center Y representing a support object's usable top surface. */
    private fun topSurfaceOffset(target: AnimationSceneCardSubject): Float {
        val hint = "${target.name} ${target.description} ${target.styleHint.orEmpty()}".lowercase()
        return when (target.shape) {
            AnimationSceneCardShape.FURNITURE -> when {
                "chair" in hint || "sofa" in hint || "couch" in hint -> 0.02f
                else -> 0.28f
            }
            AnimationSceneCardShape.TREE -> 0.36f
            AnimationSceneCardShape.ENVIRONMENT_OBJECT -> when {
                "house" in hint || "roof" in hint || "building" in hint -> 0.32f
                "branch" in hint -> 0.08f
                "rock" in hint || "stone" in hint -> 0.24f
                else -> 0.35f
            }
            else -> 0.44f
        }
    }
}

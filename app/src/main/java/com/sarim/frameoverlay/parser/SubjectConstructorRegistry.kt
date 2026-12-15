package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.AnimationDrawingBlueprint
import com.sarim.frameoverlay.model.AnimationDrawingJointPlan
import com.sarim.frameoverlay.model.AnimationDrawingLayerRole
import com.sarim.frameoverlay.model.AnimationDrawingPartPlan
import com.sarim.frameoverlay.model.AnimationDrawingPoint
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.ColorRole
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Result returned by a deterministic [SubjectConstructor].
 *
 * [bottomLocalY] is the bottom-most visible normalized contour coordinate (0..1) inside the
 * blueprint's local box so ground-contact calculations rest cleanly on ground surfaces.
 */
data class ConstructedSubjectGeometry(
    val scaleX: Float,
    val scaleY: Float,
    val joints: List<AnimationDrawingJointPlan>,
    val parts: List<AnimationDrawingPartPlan>,
    val kind: String,
    val bottomLocalY: Float = 0.95f,
    val secondaryJointIds: List<String> = emptyList(),
)

/** Extensible contract for building deterministic 2D vector drawing blueprints from a scene card. */
fun interface SubjectConstructor {
    fun construct(subject: AnimationSceneCardSubject, stage: AnimationStage): ConstructedSubjectGeometry
}

/**
 * Reusable registry mapping [AnimationSceneCardShape] identifiers to deterministic Kotlin
 * 2D drawing constructors.
 *
 * Primitives: CIRCLE, RECTANGLE, ROUNDED_RECTANGLE, TRIANGLE, ELLIPSE, LINE, CURVE, ARC, PATH, POLYGON.
 * Simple stylized semantic constructors: BALL, BOX, HUMAN, ANIMAL (cat, dog, bird, fish, rabbit, horse),
 * TREE (round, pine), VEHICLE (car, truck, rocket), FURNITURE (table, chair), ENVIRONMENT_OBJECT
 * (cloud, sun, moon, house/roof, building, door, window, road, hill, mountain, rock, flower, leaf).
 * Compositional fallback: COMPOSITE (builds novel concepts from reusable primitive components).
 */
object SubjectConstructorRegistry {
    private val constructors = LinkedHashMap<AnimationSceneCardShape, SubjectConstructor>()

    init {
        registerDefaults()
    }

    fun register(shape: AnimationSceneCardShape, constructor: SubjectConstructor) {
        synchronized(constructors) {
            constructors[shape] = constructor
        }
    }

    fun constructorFor(shape: AnimationSceneCardShape): SubjectConstructor =
        synchronized(constructors) {
            constructors[shape]
                ?: throw IllegalArgumentException("No deterministic subject constructor registered for shape: ${shape.name}")
        }

    fun supportedShapes(): Set<AnimationSceneCardShape> =
        synchronized(constructors) { constructors.keys.toSet() }

    /** The subject's finished geometry: its constructor, then round blinking eyes and a talking mouth for every eyed being. */
    fun construct(subject: AnimationSceneCardSubject, stage: AnimationStage): ConstructedSubjectGeometry =
        withMouth(roundEyes(constructorFor(subject.shape).construct(subject, stage)))

    /** Builds a complete [AnimationSubjectPlan] for the given scene-card subject and stage. */
    fun buildSubjectPlan(
        subject: AnimationSceneCardSubject,
        drawingOrder: Int,
        stage: AnimationStage,
        stylePreset: ArtStylePreset = ArtStylePreset.FLAT_CARTOON,
    ): AnimationSubjectPlan {
        val constructed = construct(subject, stage)
        val orientedJoints = if (subject.facingLeft) {
            constructed.joints.map { it.copy(bindX = (1f - it.bindX).coerceIn(0f, 1f)) }
        } else {
            constructed.joints
        }
        val orientedParts = if (subject.facingLeft) {
            constructed.parts.map { part ->
                part.copy(
                    points = part.points.map { pt -> AnimationDrawingPoint((1f - pt.x).coerceIn(0f, 1f), pt.y) },
                    fillSeed = part.fillSeed?.let { seed -> AnimationDrawingPoint((1f - seed.x).coerceIn(0f, 1f), seed.y) },
                )
            }
        } else {
            constructed.parts
        }
        val styledParts = if (stylePreset == ArtStylePreset.OUTLINE_ONLY) {
            orientedParts.map { it.copy(fillRole = null, fillSeed = null) }
        } else {
            orientedParts
        }
        val blueprint = AnimationDrawingBlueprint(
            anchorX = subject.x.coerceIn(0f, 1f),
            anchorY = subject.y.coerceIn(0f, 1f),
            scaleX = constructed.scaleX.coerceIn(0.02f, 1.5f),
            scaleY = constructed.scaleY.coerceIn(0.02f, 1.5f),
            joints = orientedJoints,
            parts = styledParts,
        )
        val depth = DepthPlane.parseOrNull(subject.depthPlane)
        val layerRole = depth?.layerRole ?: AnimationDrawingLayerRole.SUBJECT
        val resolvedOrder = (depth?.orderBase ?: 0) + drawingOrder + 1
        val identity = buildString {
            append(subject.description)
            subject.approximationNote?.takeIf { it.isNotBlank() }?.let { note ->
                append(" [approximation: ").append(note).append("]")
            }
        }
        return AnimationSubjectPlan(
            id = subject.id,
            name = subject.name,
            kind = constructed.kind,
            species = subject.styleHint ?: subject.description,
            visualIdentity = identity,
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
            drawingOrder = resolvedOrder,
            layerRole = layerRole,
            continuityLocks = buildList {
                add(subject.shape.name)
                add(subject.color.name)
                add(subject.description)
                subject.styleHint?.let { add("style:$it") }
                subject.expression?.takeIf { it.isNotBlank() }?.let { add("expression:${it.lowercase()}") }
                if (subject.facingLeft) add("facing:left")
                subject.morphTargetShape?.let { add("morph:${it.name}") }
            },
            drawingBlueprint = blueprint,
        )
    }

    /** Computes stage-normalized center Y at which a subject's bottom edge rests on [groundY]. */
    fun restingCenterY(
        subject: AnimationSceneCardSubject,
        groundY: Float,
        stage: AnimationStage = AnimationStage(1920, 1080),
    ): Float {
        val constructed = constructorFor(subject.shape).construct(subject, stage)
        val halfBelowCenter = (constructed.bottomLocalY - 0.5f) * constructed.scaleY
        return (groundY - halfBelowCenter).coerceIn(0.08f, 0.94f)
    }

    /** Returns the bottom-most visible local Y coordinate (0..1) of a shape's default silhouette. */
    fun bottomLocalYFor(shape: AnimationSceneCardShape): Float = when (shape) {
        AnimationSceneCardShape.CIRCLE, AnimationSceneCardShape.BALL -> 0.96f
        AnimationSceneCardShape.RECTANGLE, AnimationSceneCardShape.ROUNDED_RECTANGLE -> 0.95f
        AnimationSceneCardShape.BOX -> 0.94f
        AnimationSceneCardShape.TRIANGLE -> 0.94f
        AnimationSceneCardShape.ELLIPSE -> 0.95f
        AnimationSceneCardShape.LINE, AnimationSceneCardShape.CURVE, AnimationSceneCardShape.ARC, AnimationSceneCardShape.PATH -> 0.70f
        AnimationSceneCardShape.POLYGON -> 0.94f
        AnimationSceneCardShape.HUMAN -> 0.96f
        AnimationSceneCardShape.ANIMAL -> 0.95f
        AnimationSceneCardShape.TREE -> 0.96f
        AnimationSceneCardShape.VEHICLE -> 0.95f
        AnimationSceneCardShape.FURNITURE -> 0.95f
        AnimationSceneCardShape.ENVIRONMENT_OBJECT -> 0.95f
        AnimationSceneCardShape.COMPOSITE -> 0.95f
    }

    fun rectanglePoints(left: Float, top: Float, right: Float, bottom: Float): List<AnimationDrawingPoint> = listOf(
        AnimationDrawingPoint(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f)),
        AnimationDrawingPoint(right.coerceIn(0f, 1f), top.coerceIn(0f, 1f)),
        AnimationDrawingPoint(right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f)),
        AnimationDrawingPoint(left.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f)),
    )

    fun roundedRectanglePoints(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radiusFraction: Float = 0.18f,
        segmentsPerCorner: Int = 4,
    ): List<AnimationDrawingPoint> {
        val w = (right - left).coerceAtLeast(0.02f)
        val h = (bottom - top).coerceAtLeast(0.02f)
        val r = (min(w, h) * radiusFraction.coerceIn(0.04f, 0.45f)).coerceAtMost(min(w, h) * 0.48f)
        val segs = segmentsPerCorner.coerceIn(2, 6)
        val result = ArrayList<AnimationDrawingPoint>(segs * 4 + 5)
        val corners = listOf(
            Triple(right - r, top + r, -PI.toFloat() / 2f),
            Triple(right - r, bottom - r, 0f),
            Triple(left + r, bottom - r, PI.toFloat() / 2f),
            Triple(left + r, top + r, PI.toFloat()),
        )
        corners.forEach { (cx, cy, startAngle) ->
            for (step in 0..segs) {
                val angle = startAngle + (PI.toFloat() / 2f) * (step.toFloat() / segs)
                result += AnimationDrawingPoint(
                    (cx + r * cos(angle)).coerceIn(0f, 1f),
                    (cy + r * sin(angle)).coerceIn(0f, 1f),
                )
            }
        }
        result += result.first()
        return result
    }

    fun ellipsePoints(cx: Float, cy: Float, rx: Float, ry: Float, segments: Int = 24): List<AnimationDrawingPoint> {
        val count = segments.coerceIn(8, 48)
        return (0..count).map { index ->
            val angle = 2f * PI.toFloat() * index / count.toFloat()
            AnimationDrawingPoint(
                (cx + rx * cos(angle)).coerceIn(0f, 1f),
                (cy + ry * sin(angle)).coerceIn(0f, 1f),
            )
        }
    }

    fun arcPoints(
        cx: Float,
        cy: Float,
        rx: Float,
        ry: Float,
        startDeg: Float,
        sweepDeg: Float,
        segments: Int = 14,
    ): List<AnimationDrawingPoint> {
        val count = segments.coerceIn(3, 40)
        return (0..count).map { index ->
            val deg = startDeg + sweepDeg * (index.toFloat() / count.toFloat())
            val rad = deg * (PI.toFloat() / 180f)
            AnimationDrawingPoint(
                (cx + rx * cos(rad)).coerceIn(0f, 1f),
                (cy + ry * sin(rad)).coerceIn(0f, 1f),
            )
        }
    }

    fun regularPolygonPoints(
        sides: Int,
        cx: Float = 0.5f,
        cy: Float = 0.5f,
        rx: Float = 0.44f,
        ry: Float = 0.44f,
        startAngleRadians: Float = -PI.toFloat() / 2f,
    ): List<AnimationDrawingPoint> {
        val n = sides.coerceIn(3, 16)
        val pts = (0 until n).map { index ->
            val angle = startAngleRadians + 2f * PI.toFloat() * index / n.toFloat()
            AnimationDrawingPoint(
                (cx + rx * cos(angle)).coerceIn(0f, 1f),
                (cy + ry * sin(angle)).coerceIn(0f, 1f),
            )
        }
        return pts + pts.first()
    }

    private fun registerDefaults() {
        register(AnimationSceneCardShape.CIRCLE) { subject, stage ->
            val (w, h) = pixelEqualDimensions(subject.width, subject.height, stage)
            ConstructedSubjectGeometry(
                scaleX = w,
                scaleY = h,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "body",
                        jointId = "root",
                        points = ellipsePoints(0.5f, 0.5f, 0.46f, 0.46f, segments = 24),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                        depthOrder = 0,
                        smooth = true,
                    ),
                ),
                kind = "circle",
                bottomLocalY = 0.96f,
            )
        }

        register(AnimationSceneCardShape.RECTANGLE) { subject, stage ->
            val descriptor = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
            val explicitlySquare = Regex("""\b(square|cube)\b""").containsMatchIn(descriptor) &&
                !Regex("""\b(rectangular|rectangle|oblong|wide|long|flat|tall)\b""").containsMatchIn(descriptor)
            val (w, h) = if (explicitlySquare) {
                pixelEqualDimensions(subject.width, subject.height, stage)
            } else {
                subject.width to subject.height
            }
            // Keep RECTANGLE as a single crisp 4-vertex closed part (5 points after closing).
            ConstructedSubjectGeometry(
                scaleX = w,
                scaleY = h,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "body",
                        jointId = "root",
                        points = rectanglePoints(0.05f, 0.05f, 0.95f, 0.95f),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                        depthOrder = 0,
                        smooth = false,
                    ),
                ),
                kind = "rectangle",
                bottomLocalY = 0.95f,
            )
        }

        register(AnimationSceneCardShape.ROUNDED_RECTANGLE) { subject, _ ->
            val radius = (subject.cornerRadius ?: 0.20f).coerceIn(0.05f, 0.42f)
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "body",
                        jointId = "root",
                        points = roundedRectanglePoints(0.05f, 0.05f, 0.95f, 0.95f, radiusFraction = radius, segmentsPerCorner = 4),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                        depthOrder = 0,
                        smooth = false,
                    ),
                ),
                kind = "rounded_rectangle",
                bottomLocalY = 0.95f,
            )
        }

        register(AnimationSceneCardShape.TRIANGLE) { subject, _ ->
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "body",
                        jointId = "root",
                        points = listOf(
                            AnimationDrawingPoint(0.5f, 0.04f),
                            AnimationDrawingPoint(0.96f, 0.94f),
                            AnimationDrawingPoint(0.04f, 0.94f),
                            AnimationDrawingPoint(0.5f, 0.04f),
                        ),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = AnimationDrawingPoint(0.5f, 0.64f),
                        depthOrder = 0,
                        smooth = false,
                    ),
                ),
                kind = "triangle",
                bottomLocalY = 0.94f,
            )
        }

        register(AnimationSceneCardShape.ELLIPSE) { subject, _ ->
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "body",
                        jointId = "root",
                        points = ellipsePoints(0.5f, 0.5f, 0.46f, 0.45f, segments = 24),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                        depthOrder = 0,
                        smooth = true,
                    ),
                ),
                kind = "ellipse",
                bottomLocalY = 0.95f,
            )
        }

        register(AnimationSceneCardShape.LINE) { subject, _ ->
            val pts = if (subject.customPoints.size in 2..64) subject.customPoints
            else listOf(AnimationDrawingPoint(0.05f, 0.5f), AnimationDrawingPoint(0.95f, 0.5f))
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "segment",
                        jointId = "root",
                        points = pts,
                        closed = false,
                        strokeRole = subject.color,
                        depthOrder = 0,
                        smooth = false,
                    ),
                ),
                kind = "line",
                bottomLocalY = pts.maxOf { it.y },
            )
        }

        register(AnimationSceneCardShape.CURVE) { subject, _ ->
            val pts = if (subject.customPoints.size in 3..64) subject.customPoints
            else listOf(
                AnimationDrawingPoint(0.08f, 0.72f),
                AnimationDrawingPoint(0.35f, 0.24f),
                AnimationDrawingPoint(0.68f, 0.74f),
                AnimationDrawingPoint(0.92f, 0.28f),
            )
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "curve",
                        jointId = "root",
                        points = pts,
                        closed = false,
                        strokeRole = subject.color,
                        depthOrder = 0,
                        smooth = true,
                    ),
                ),
                kind = "curve",
                bottomLocalY = pts.maxOf { it.y },
            )
        }

        register(AnimationSceneCardShape.ARC) { subject, _ ->
            val pts = if (subject.customPoints.size in 3..64) subject.customPoints
            else arcPoints(0.50f, 0.72f, 0.42f, 0.48f, startDeg = 180f, sweepDeg = 180f, segments = 14)
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "arc",
                        jointId = "root",
                        points = pts,
                        closed = false,
                        strokeRole = subject.color,
                        depthOrder = 0,
                        smooth = true,
                    ),
                ),
                kind = "arc",
                bottomLocalY = pts.maxOf { it.y },
            )
        }

        register(AnimationSceneCardShape.PATH) { subject, _ ->
            val pts = if (subject.customPoints.size in 2..64) subject.customPoints
            else listOf(
                AnimationDrawingPoint(0.06f, 0.68f),
                AnimationDrawingPoint(0.38f, 0.50f),
                AnimationDrawingPoint(0.68f, 0.56f),
                AnimationDrawingPoint(0.94f, 0.34f),
            )
            val closed = pts.size >= 4 && pts.first() == pts.last()
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "path",
                        jointId = "root",
                        points = pts,
                        closed = closed,
                        strokeRole = if (closed) ColorRole.OUTLINE else subject.color,
                        fillRole = if (closed) subject.color else null,
                        fillSeed = if (closed) polygonCentroid(pts) else null,
                        depthOrder = 0,
                        smooth = false,
                    ),
                ),
                kind = "path",
                bottomLocalY = pts.maxOf { it.y },
            )
        }

        register(AnimationSceneCardShape.POLYGON) { subject, _ ->
            val text = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
            val pts = if (subject.customPoints.size in 3..60) {
                val base = subject.customPoints
                if (base.first() == base.last()) base else base + base.first()
            } else if (Regex("""\bstar\b""").containsMatchIn(text)) {
                starPoints(5, 0.5f, 0.5f, 0.45f, 0.20f)
            } else if (Regex("""\bdiamond\b|\brhombus\b""").containsMatchIn(text)) {
                listOf(
                    AnimationDrawingPoint(0.50f, 0.05f),
                    AnimationDrawingPoint(0.95f, 0.50f),
                    AnimationDrawingPoint(0.50f, 0.95f),
                    AnimationDrawingPoint(0.05f, 0.50f),
                    AnimationDrawingPoint(0.50f, 0.05f),
                )
            } else {
                val sides = subject.sides ?: when {
                    Regex("""\boctagon\b""").containsMatchIn(text) -> 8
                    Regex("""\bhexagon\b""").containsMatchIn(text) -> 6
                    Regex("""\bpentagon\b""").containsMatchIn(text) -> 5
                    else -> 6
                }
                regularPolygonPoints(sides)
            }
            ConstructedSubjectGeometry(
                scaleX = subject.width,
                scaleY = subject.height,
                joints = rootOnly(),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "body",
                        jointId = "root",
                        points = pts,
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = polygonCentroid(pts),
                        depthOrder = 0,
                        smooth = false,
                    ),
                ),
                kind = "polygon",
                bottomLocalY = pts.maxOf { it.y },
            )
        }

        register(AnimationSceneCardShape.BALL) { subject, stage ->
            shapedBody(subject.styleHint, subject.color)?.let { (joints, parts) ->
                return@register ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, subject.styleHint ?: "ball", bottomLocalY = 0.96f)
            }
            val (w, h) = pixelEqualDimensions(subject.width, subject.height, stage)
            val isRolling = Regex("""\b(roll|rolling|spin|spinning|wheel)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn("${subject.motionName} ${subject.motionIntent} ${subject.description}")
            val parts = mutableListOf(
                AnimationDrawingPartPlan(
                    id = "ball_body",
                    jointId = "root",
                    points = ellipsePoints(0.5f, 0.5f, 0.46f, 0.46f, segments = 24),
                    closed = true,
                    strokeRole = ColorRole.OUTLINE,
                    fillRole = subject.color,
                    fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                    depthOrder = 0,
                    smooth = true,
                ),
                AnimationDrawingPartPlan(
                    id = "ball_highlight",
                    jointId = "root",
                    points = listOf(
                        AnimationDrawingPoint(0.28f, 0.34f),
                        AnimationDrawingPoint(0.36f, 0.24f),
                        AnimationDrawingPoint(0.49f, 0.20f),
                    ),
                    closed = false,
                    strokeRole = ColorRole.HIGHLIGHT,
                    depthOrder = 1,
                    smooth = true,
                ),
            )
            if (isRolling) {
                parts += AnimationDrawingPartPlan(
                    id = "ball_seam",
                    jointId = "root",
                    points = listOf(
                        AnimationDrawingPoint(0.50f, 0.08f),
                        AnimationDrawingPoint(0.62f, 0.50f),
                        AnimationDrawingPoint(0.50f, 0.92f),
                    ),
                    closed = false,
                    strokeRole = ColorRole.OUTLINE,
                    depthOrder = 2,
                    smooth = true,
                )
            }
            val detail = scienceDetail(subject.styleHint)
            parts += detail
            // Atom orbits and electrons sit on a `spin` joint at the centre; it turns on its own (MotionGeneratorRegistry).
            val joints = if (detail.any { it.jointId == "spin" }) rootOnly() + AnimationDrawingJointPlan("spin", "root", 0.5f, 0.5f) else rootOnly()
            ConstructedSubjectGeometry(w, h, joints, parts, "ball", bottomLocalY = 0.96f)
        }

        register(AnimationSceneCardShape.BOX) { subject, stage ->
            val descriptor = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
            val explicitlySquare = Regex("""\b(square|cube)\b""").containsMatchIn(descriptor) &&
                !Regex("""\b(rectangular|rectangle|oblong|wide|long|flat|tall)\b""").containsMatchIn(descriptor)
            val (w, h) = if (explicitlySquare) pixelEqualDimensions(subject.width, subject.height, stage)
            else subject.width to subject.height
            val wantsPerspective = Regex("""\b(perspective|isometric|three[\s-]?quarter|side\s+face|top\s+face)\b""").containsMatchIn(descriptor)
            val isCrate = Regex("""\b(crate|wooden|cardboard|package|parcel|lid)\b""").containsMatchIn(descriptor)
            val parts = if (wantsPerspective) {
                listOf(
                    AnimationDrawingPartPlan(
                        id = "top_face",
                        jointId = "root",
                        points = listOf(
                            AnimationDrawingPoint(0.06f, 0.28f),
                            AnimationDrawingPoint(0.24f, 0.10f),
                            AnimationDrawingPoint(0.94f, 0.10f),
                            AnimationDrawingPoint(0.76f, 0.28f),
                        ),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = AnimationDrawingPoint(0.50f, 0.19f),
                        depthOrder = 0,
                        smooth = false,
                    ),
                    AnimationDrawingPartPlan(
                        id = "side_face",
                        jointId = "root",
                        points = listOf(
                            AnimationDrawingPoint(0.76f, 0.28f),
                            AnimationDrawingPoint(0.94f, 0.10f),
                            AnimationDrawingPoint(0.94f, 0.76f),
                            AnimationDrawingPoint(0.76f, 0.94f),
                        ),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = ColorRole.SHADOW,
                        fillSeed = AnimationDrawingPoint(0.85f, 0.52f),
                        depthOrder = 1,
                        smooth = false,
                    ),
                    AnimationDrawingPartPlan(
                        id = "front_face",
                        jointId = "root",
                        points = rectanglePoints(0.06f, 0.28f, 0.76f, 0.94f),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = subject.color,
                        fillSeed = AnimationDrawingPoint(0.41f, 0.61f),
                        depthOrder = 2,
                        smooth = false,
                    ),
                )
            } else if (isCrate) {
                listOf(
                    AnimationDrawingPartPlan("body", "root", rectanglePoints(0.05f, 0.06f, 0.95f, 0.94f), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.5f, 0.5f), 0, false),
                    AnimationDrawingPartPlan("lid_seam", "root", listOf(AnimationDrawingPoint(0.05f, 0.24f), AnimationDrawingPoint(0.95f, 0.24f)), false, ColorRole.OUTLINE, null, null, 1, false),
                    AnimationDrawingPartPlan("center_tape", "root", listOf(AnimationDrawingPoint(0.50f, 0.06f), AnimationDrawingPoint(0.50f, 0.24f)), false, ColorRole.OUTLINE, null, null, 2, false),
                )
            } else {
                listOf(
                    AnimationDrawingPartPlan("body", "root", rectanglePoints(0.05f, 0.06f, 0.95f, 0.94f), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.5f, 0.5f), 0, false),
                    AnimationDrawingPartPlan("top_highlight", "root", listOf(AnimationDrawingPoint(0.11f, 0.14f), AnimationDrawingPoint(0.89f, 0.14f)), false, ColorRole.HIGHLIGHT, null, null, 1, false),
                )
            }
            ConstructedSubjectGeometry(w, h, rootOnly(), parts, "box", bottomLocalY = 0.94f)
        }

        register(AnimationSceneCardShape.HUMAN) { subject, _ -> buildHuman(subject) }
        register(AnimationSceneCardShape.ANIMAL) { subject, _ -> buildAnimal(subject) }
        register(AnimationSceneCardShape.TREE) { subject, _ -> buildTree(subject) }
        register(AnimationSceneCardShape.VEHICLE) { subject, _ -> buildVehicle(subject) }
        register(AnimationSceneCardShape.FURNITURE) { subject, _ -> buildFurniture(subject) }
        register(AnimationSceneCardShape.ENVIRONMENT_OBJECT) { subject, stage -> buildEnvironmentObject(subject, stage) }
        register(AnimationSceneCardShape.COMPOSITE) { subject, _ -> buildComposite(subject) }
    }

    private fun buildHuman(subject: AnimationSceneCardSubject): ConstructedSubjectGeometry {
        val feeling = (subject.expression ?: "").lowercase()
        val eyeScale = if (feeling == "scared" || feeling == "surprised") 1.25f else 1f
        val joints = listOf(
            AnimationDrawingJointPlan("root", null, 0.50f, 0.55f),
            AnimationDrawingJointPlan("torso", "root", 0.50f, 0.55f),
            AnimationDrawingJointPlan("head", "torso", 0.50f, 0.28f),
            // Jaw hinge at the left mouth corner: spoken lines swing the mouth wedge open and shut.
            AnimationDrawingJointPlan("jaw", "head", 0.465f, 0.25f),
            // Eyes hinge on their own centre line so a blink squeezes them shut vertically.
            AnimationDrawingJointPlan("eyes", "head", 0.50f, 0.197f),
            // Pupils ride their own joint inside the eyes so they can look toward another character.
            AnimationDrawingJointPlan("gaze", "eyes", 0.50f, 0.197f),
            // Long hair hangs from the crown and sways behind the head (follow-through).
            AnimationDrawingJointPlan("hair", "head", 0.50f, 0.09f),
            // Two-joint limbs: shoulder -> elbow, hip -> knee. Upper bones keep legacy IDs.
            AnimationDrawingJointPlan("left_arm", "torso", 0.36f, 0.36f),
            AnimationDrawingJointPlan("left_forearm", "left_arm", 0.31f, 0.465f),
            AnimationDrawingJointPlan("right_arm", "torso", 0.64f, 0.36f),
            AnimationDrawingJointPlan("right_forearm", "right_arm", 0.69f, 0.465f),
            AnimationDrawingJointPlan("left_leg", "root", 0.43f, 0.64f),
            AnimationDrawingJointPlan("left_shin", "left_leg", 0.43f, 0.775f),
            AnimationDrawingJointPlan("right_leg", "root", 0.57f, 0.64f),
            AnimationDrawingJointPlan("right_shin", "right_leg", 0.57f, 0.775f),
        )
        val outfitRole = if (subject.color == ColorRole.SKIN) ColorRole.FABRIC else subject.color
        val pantsRole = if (outfitRole == ColorRole.SHADOW) ColorRole.STONE else ColorRole.SHADOW
        val outfit = HumanOutfit.from(subject)
        val parts = outfit.cape() + listOf(
            // Far (left) limbs sit behind the torso; each segment is its own editable contour.
            AnimationDrawingPartPlan("left_arm", "left_arm", capsule(0.265f, 0.35f, 0.355f, 0.475f), true, ColorRole.OUTLINE, outfitRole, AnimationDrawingPoint(0.31f, 0.41f), 0, true),
            AnimationDrawingPartPlan("left_forearm", "left_forearm", capsule(0.27f, 0.455f, 0.35f, 0.585f), true, ColorRole.OUTLINE, outfitRole, AnimationDrawingPoint(0.31f, 0.52f), 1, true),
            AnimationDrawingPartPlan("left_hand", "left_forearm", ellipsePoints(0.31f, 0.61f, 0.045f, 0.035f, 10), true, ColorRole.OUTLINE, ColorRole.SKIN, AnimationDrawingPoint(0.31f, 0.61f), 2, true),
            AnimationDrawingPartPlan("left_leg", "left_leg", capsule(0.38f, 0.63f, 0.48f, 0.785f), true, ColorRole.OUTLINE, pantsRole, AnimationDrawingPoint(0.43f, 0.71f), 3, true),
            AnimationDrawingPartPlan("left_shin", "left_shin", capsule(0.385f, 0.765f, 0.475f, 0.91f), true, ColorRole.OUTLINE, pantsRole, AnimationDrawingPoint(0.43f, 0.84f), 4, true),
            AnimationDrawingPartPlan("left_foot", "left_shin", capsule(0.37f, 0.90f, 0.50f, 0.96f), true, ColorRole.OUTLINE, ColorRole.HAIR, AnimationDrawingPoint(0.43f, 0.93f), 5, true),
            AnimationDrawingPartPlan("right_leg", "right_leg", capsule(0.52f, 0.63f, 0.62f, 0.785f), true, ColorRole.OUTLINE, pantsRole, AnimationDrawingPoint(0.57f, 0.71f), 6, true),
            AnimationDrawingPartPlan("right_shin", "right_shin", capsule(0.525f, 0.765f, 0.615f, 0.91f), true, ColorRole.OUTLINE, pantsRole, AnimationDrawingPoint(0.57f, 0.84f), 7, true),
            AnimationDrawingPartPlan("right_foot", "right_shin", capsule(0.51f, 0.90f, 0.64f, 0.96f), true, ColorRole.OUTLINE, ColorRole.HAIR, AnimationDrawingPoint(0.57f, 0.93f), 8, true),
            AnimationDrawingPartPlan(
                "torso", "torso",
                listOf(
                    AnimationDrawingPoint(0.38f, 0.335f), AnimationDrawingPoint(0.50f, 0.325f), AnimationDrawingPoint(0.62f, 0.335f),
                    AnimationDrawingPoint(0.655f, 0.37f), AnimationDrawingPoint(0.63f, 0.50f), AnimationDrawingPoint(0.615f, 0.65f),
                    AnimationDrawingPoint(0.385f, 0.65f), AnimationDrawingPoint(0.37f, 0.50f), AnimationDrawingPoint(0.345f, 0.37f),
                    AnimationDrawingPoint(0.38f, 0.335f),
                ),
                true, ColorRole.OUTLINE, outfitRole, AnimationDrawingPoint(0.50f, 0.49f), 9, true,
            ),
        ) + outfit.skirt(outfitRole) + listOf(
            backHairPart(subject),
            AnimationDrawingPartPlan("head", "head", ellipsePoints(0.50f, 0.19f, 0.14f, 0.12f, 18), true, ColorRole.OUTLINE, ColorRole.SKIN, AnimationDrawingPoint(0.50f, 0.20f), 10, true),
            AnimationDrawingPartPlan(
                "hair_cap", "head",
                listOf(
                    AnimationDrawingPoint(0.355f, 0.18f),
                    AnimationDrawingPoint(0.37f, 0.10f),
                    AnimationDrawingPoint(0.44f, 0.06f),
                    AnimationDrawingPoint(0.53f, 0.055f),
                    AnimationDrawingPoint(0.61f, 0.08f),
                    AnimationDrawingPoint(0.645f, 0.17f),
                    AnimationDrawingPoint(0.60f, 0.135f),
                    AnimationDrawingPoint(0.56f, 0.15f),
                    AnimationDrawingPoint(0.52f, 0.12f),
                    AnimationDrawingPoint(0.47f, 0.145f),
                    AnimationDrawingPoint(0.42f, 0.125f),
                    AnimationDrawingPoint(0.355f, 0.18f),
                ),
                true, ColorRole.OUTLINE, ColorRole.HAIR, AnimationDrawingPoint(0.50f, 0.09f), 11, true,
            ),
        ) + listOf(0.445f to "left", 0.555f to "right").flatMap { (ex, side) ->
            listOf(
                AnimationDrawingPartPlan("${side}_eye", "eyes", ellipsePoints(ex, 0.195f, 0.03f * eyeScale, 0.032f * eyeScale, 14), true, ColorRole.OUTLINE, ColorRole.CLOUD, AnimationDrawingPoint(ex, 0.195f), 12, true),
                AnimationDrawingPartPlan("${side}_pupil", "gaze", ellipsePoints(ex + 0.004f, 0.199f, 0.017f, 0.02f, 12), true, ColorRole.OUTLINE, ColorRole.OUTLINE, AnimationDrawingPoint(ex + 0.004f, 0.199f), 12, true),
                AnimationDrawingPartPlan("${side}_brow", "head", browPoints(ex, side == "left", feeling), false, ColorRole.HAIR, null, null, 12, true),
                AnimationDrawingPartPlan("${side}_cheek", "head", ellipsePoints(ex + (if (side == "left") -0.03f else 0.03f), 0.235f, 0.02f, 0.011f, 10), true, ColorRole.ACCENT, ColorRole.ACCENT, AnimationDrawingPoint(ex + (if (side == "left") -0.03f else 0.03f), 0.235f), 12, true),
            )
        } + outfit.beard() + listOf(
            buildHumanMouthPart(subject),
            AnimationDrawingPartPlan("mouth_gape", "jaw", listOf(AnimationDrawingPoint(0.465f, 0.25f), AnimationDrawingPoint(0.50f, 0.25f), AnimationDrawingPoint(0.535f, 0.25f), AnimationDrawingPoint(0.535f, 0.254f)), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.52f, 0.2513f), 15, true),
            AnimationDrawingPartPlan("right_arm", "right_arm", capsule(0.645f, 0.35f, 0.735f, 0.475f), true, ColorRole.OUTLINE, outfitRole, AnimationDrawingPoint(0.69f, 0.41f), 15, true),
            AnimationDrawingPartPlan("right_forearm", "right_forearm", capsule(0.65f, 0.455f, 0.73f, 0.585f), true, ColorRole.OUTLINE, outfitRole, AnimationDrawingPoint(0.69f, 0.52f), 16, true),
            AnimationDrawingPartPlan("right_hand", "right_forearm", ellipsePoints(0.69f, 0.61f, 0.045f, 0.035f, 10), true, ColorRole.OUTLINE, ColorRole.SKIN, AnimationDrawingPoint(0.69f, 0.61f), 17, true),
        )
        val robot = Regex("""\b(robot|robots|android|droid|cyborg)\b""", RegexOption.IGNORE_CASE)
            .containsMatchIn("${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}")
        val body = if (!robot) parts + outfit.hat(outfitRole) else {
            // Robot: same rig and poses, metal instead of skin and hair, square head and an antenna.
            val noHair = setOf("hair_cap", "back_hair", "left_brow", "right_brow", "left_cheek", "right_cheek", "beard", "cape", "skirt")
            parts.filter { it.id !in noHair }.map { part ->
                when {
                    part.id == "head" -> part.copy(points = roundedRectanglePoints(0.37f, 0.07f, 0.63f, 0.31f, 0.18f, 3), fillRole = ColorRole.STONE)
                    part.fillRole == ColorRole.SKIN || part.fillRole == ColorRole.HAIR -> part.copy(fillRole = ColorRole.STONE)
                    else -> part
                }
            } + listOf(
                AnimationDrawingPartPlan("antenna", "head", listOf(AnimationDrawingPoint(0.50f, 0.07f), AnimationDrawingPoint(0.50f, 0.01f)), false, ColorRole.OUTLINE, null, null, 0, false),
                AnimationDrawingPartPlan("antenna_light", "head", ellipsePoints(0.50f, 0.012f, 0.018f, 0.012f, 10), true, ColorRole.OUTLINE, ColorRole.RED, AnimationDrawingPoint(0.50f, 0.012f), 0, true),
                AnimationDrawingPartPlan("chest_panel", "torso", roundedRectanglePoints(0.44f, 0.40f, 0.56f, 0.50f, 0.2f, 3), true, ColorRole.OUTLINE, ColorRole.WATER, AnimationDrawingPoint(0.50f, 0.45f), 0, true),
            )
        }
        val built = ConstructedSubjectGeometry(
            scaleX = subject.width,
            scaleY = subject.height,
            joints = if (outfit.cape) joints + AnimationDrawingJointPlan("cape", "torso", 0.50f, 0.34f) else joints,
            parts = body,
            kind = if (robot) "robot" else "human",
            bottomLocalY = 0.96f,
            secondaryJointIds = listOf(
                "left_leg", "right_leg", "left_arm", "right_arm", "head", "jaw",
                "left_shin", "right_shin", "left_forearm", "right_forearm", "torso",
            ),
        )
        val look = if (robot) built else mythLook(subject, built)
        return look.copy(parts = look.parts.mapIndexed { i, part -> part.copy(depthOrder = i) })
    }

    /**
     * Myth beings on the person rig (same joints, so every pose and motion still works), marked out by their own
     * story words: pointed ears (elf, fairy, goblin), fairy wings, horns and muzzle (minotaur), one eye (cyclops),
     * snake hair (medusa), smoke tail (genie), fish tail (mermaid), bandages (mummy), skin colour, crown (royals).
     */
    private fun mythLook(subject: AnimationSceneCardSubject, c: ConstructedSubjectGeometry): ConstructedSubjectGeometry {
        val t = lookText(subject)
        fun has(words: String) = Regex("""\b(?:$words)\b""", RegexOption.IGNORE_CASE).containsMatchIn(t)
        val mummy = subject.styleHint == "mummy"
        var parts = c.parts
        val joints = c.joints.toMutableList()
        val secondary = c.secondaryJointIds.toMutableList()
        fun insertBefore(id: String, extra: List<AnimationDrawingPartPlan>) { parts = parts.flatMap { if (it.id == id) extra + it else listOf(it) } }
        fun insertAfter(id: String, extra: List<AnimationDrawingPartPlan>) { parts = parts.flatMap { if (it.id == id) listOf(it) + extra else listOf(it) } }
        fun drop(vararg ids: String) { parts = parts.filter { it.id !in ids } }
        val legs = arrayOf("left_leg", "left_shin", "left_foot", "right_leg", "right_shin", "right_foot", "skirt")
        if (has("elf|elves|fair(?:y|ies)|pix(?:ie|ies)|sprites?|goblins?|gremlins?|imps?")) insertBefore("head", listOf(
            poly("left_ear", "head", ColorRole.SKIN, AnimationDrawingPoint(0.345f, 0.165f), false, 0.38f, 0.16f, 0.27f, 0.10f, 0.38f, 0.23f, 0.38f, 0.16f),
            poly("right_ear", "head", ColorRole.SKIN, AnimationDrawingPoint(0.655f, 0.165f), false, 0.62f, 0.16f, 0.73f, 0.10f, 0.62f, 0.23f, 0.62f, 0.16f),
        ))
        if (has("fair(?:y|ies)|pix(?:ie|ies)|sprites?|icarus|daedalus")) {
            // Wings hinge at the shoulder blades; FLY beats left_wing/right_wing like a butterfly's.
            joints += AnimationDrawingJointPlan("left_wing", "torso", 0.47f, 0.40f)
            joints += AnimationDrawingJointPlan("right_wing", "torso", 0.53f, 0.40f)
            secondary += listOf("left_wing", "right_wing")
            val w = floatArrayOf(0.47f, 0.40f, 0.30f, 0.20f, 0.17f, 0.23f, 0.21f, 0.38f, 0.33f, 0.44f, 0.23f, 0.53f, 0.29f, 0.61f, 0.47f, 0.47f, 0.47f, 0.40f)
            parts = listOf(
                poly("left_wing", "left_wing", ColorRole.CLOUD, AnimationDrawingPoint(0.30f, 0.36f), true, *w),
                poly("right_wing", "right_wing", ColorRole.CLOUD, AnimationDrawingPoint(0.70f, 0.36f), true, *FloatArray(w.size) { i -> if (i % 2 == 0) 1f - w[i] else w[i] }),
            ) + parts
        }
        if (has("minotaurs?")) {
            drop("hair_cap", "back_hair")
            insertAfter("head", listOf(
                AnimationDrawingPartPlan("muzzle", "head", ellipsePoints(0.50f, 0.255f, 0.075f, 0.045f, 14), true, ColorRole.OUTLINE, ColorRole.HIGHLIGHT, AnimationDrawingPoint(0.50f, 0.255f), 0, true),
                dot("nostril_l", 0.475f, 0.232f, 0.008f, ColorRole.OUTLINE, 0).copy(jointId = "head"),
                dot("nostril_r", 0.525f, 0.232f, 0.008f, ColorRole.OUTLINE, 0).copy(jointId = "head"),
            ) + hornPair(ColorRole.CLOUD))
        }
        if (has("cyclops|cyclopes")) {
            insertBefore("left_eye", listOf(
                AnimationDrawingPartPlan("eye", "eyes", ellipsePoints(0.50f, 0.19f, 0.05f, 0.052f, 16), true, ColorRole.OUTLINE, ColorRole.CLOUD, AnimationDrawingPoint(0.50f, 0.19f), 0, true),
                AnimationDrawingPartPlan("pupil", "gaze", ellipsePoints(0.505f, 0.195f, 0.025f, 0.028f, 12), true, ColorRole.OUTLINE, ColorRole.OUTLINE, AnimationDrawingPoint(0.505f, 0.195f), 0, true),
                AnimationDrawingPartPlan("brow", "head", listOf(AnimationDrawingPoint(0.44f, 0.13f), AnimationDrawingPoint(0.50f, 0.115f), AnimationDrawingPoint(0.56f, 0.13f)), false, ColorRole.HAIR, null, null, 0, true),
            ))
            drop("left_eye", "right_eye", "left_pupil", "right_pupil", "left_brow", "right_brow")
        }
        if (has("medusa|gorgons?")) {
            // Snakes for hair: seven green coils on the hair joint, so they sway after she moves.
            drop("hair_cap", "back_hair")
            insertBefore("head", (0 until 7).map { k ->
                val a = PI.toFloat() * (0.92f - k * 0.14f)
                val dx = kotlin.math.cos(a); val dy = -sin(a)
                val bx = 0.50f + 0.13f * dx; val by = 0.19f + 0.10f * dy
                val spine = (0..5).map { i -> val r = i * 0.017f; val wig = 0.012f * sin(i * 1.7f); AnimationDrawingPoint(bx + dx * r - dy * wig, (by + dy * r + dx * wig).coerceAtLeast(0f)) }
                AnimationDrawingPartPlan("snake_$k", "hair", tube(spine, 0.022f), true, ColorRole.OUTLINE, ColorRole.FOLIAGE, spine[2], 0, true)
            })
        }
        if (has("genies?|djinn|djinni")) {
            // A genie floats on a tail of smoke that wavers on a `flame` joint instead of legs.
            drop(*legs)
            joints += AnimationDrawingJointPlan("flame", "root", 0.50f, 0.64f)
            parts = listOf(poly("smoke_tail", "flame", ColorRole.WATER, AnimationDrawingPoint(0.50f, 0.72f), true, 0.38f, 0.62f, 0.62f, 0.62f, 0.60f, 0.74f, 0.53f, 0.84f, 0.44f, 0.90f, 0.35f, 0.92f, 0.42f, 0.86f, 0.47f, 0.79f, 0.41f, 0.72f, 0.38f, 0.62f)) + parts
        }
        if (has("mermaids?|mermen|merman")) {
            // Fish tail instead of legs; the fin rides a `tail` joint that swimming swings and the spring settles.
            drop(*legs)
            joints += AnimationDrawingJointPlan("tail", "root", 0.50f, 0.84f)
            secondary += "tail"
            parts = listOf(
                poly("fish_tail", "root", ColorRole.FOLIAGE, AnimationDrawingPoint(0.50f, 0.72f), true, 0.385f, 0.62f, 0.615f, 0.62f, 0.60f, 0.72f, 0.55f, 0.82f, 0.50f, 0.86f, 0.45f, 0.82f, 0.40f, 0.72f, 0.385f, 0.62f),
                poly("tail_fin", "tail", ColorRole.FOLIAGE, AnimationDrawingPoint(0.50f, 0.90f), true, 0.50f, 0.84f, 0.58f, 0.88f, 0.66f, 0.97f, 0.52f, 0.93f, 0.50f, 0.95f, 0.48f, 0.93f, 0.34f, 0.97f, 0.42f, 0.88f, 0.50f, 0.84f),
            ) + parts
        }
        if (mummy) {
            // Wrapped from head to foot: cream cloth everywhere, no hair, dark bandage lines across body and head.
            drop("hair_cap", "back_hair", "left_cheek", "right_cheek")
            parts = parts.map { if (it.fillRole in setOf(ColorRole.SKIN, ColorRole.HAIR, ColorRole.FABRIC, ColorRole.SHADOW, subject.color) && !it.id.startsWith("mouth")) it.copy(fillRole = ColorRole.HIGHLIGHT) else it }
            insertAfter("torso", listOf(0.42f, 0.50f, 0.58f).mapIndexed { i, y -> line("bandage_$i", "torso", ColorRole.STONE, 0.37f, y + 0.02f, 0.63f, y) })
            insertAfter("head", listOf(line("bandage_head_0", "head", ColorRole.STONE, 0.37f, 0.13f, 0.63f, 0.11f), line("bandage_head_1", "head", ColorRole.STONE, 0.38f, 0.28f, 0.62f, 0.26f)))
        }
        // Gods and heroes: helmets (crested, winged, horned), animal heads, a pharaoh's headdress, Odin's eye patch.
        val crest = has("athena|athene|ares|achilles")
        val wingedHelm = has("valkyries?|hermes|thor")
        val horned = has("vikings?|loki")
        if (crest || wingedHelm || horned) insertAfter("hair_cap", listOf(
            poly("helmet", "head", ColorRole.METAL, AnimationDrawingPoint(0.50f, 0.09f), true, 0.35f, 0.17f, 0.36f, 0.09f, 0.42f, 0.045f, 0.50f, 0.035f, 0.58f, 0.045f, 0.64f, 0.09f, 0.65f, 0.17f, 0.60f, 0.145f, 0.50f, 0.135f, 0.40f, 0.145f, 0.35f, 0.17f),
        ) + (if (crest) listOf(poly("helmet_crest", "head", ColorRole.RED, AnimationDrawingPoint(0.50f, 0.018f), true, 0.36f, 0.07f, 0.42f, 0.0f, 0.58f, 0.0f, 0.66f, 0.05f, 0.60f, 0.06f, 0.50f, 0.035f, 0.42f, 0.06f, 0.36f, 0.07f)) else emptyList()) +
            (if (wingedHelm) listOf(
                poly("helmet_wing_l", "head", ColorRole.CLOUD, AnimationDrawingPoint(0.31f, 0.09f), true, 0.36f, 0.10f, 0.25f, 0.03f, 0.28f, 0.08f, 0.24f, 0.09f, 0.30f, 0.12f, 0.36f, 0.13f, 0.36f, 0.10f),
                poly("helmet_wing_r", "head", ColorRole.CLOUD, AnimationDrawingPoint(0.69f, 0.09f), true, 0.64f, 0.10f, 0.75f, 0.03f, 0.72f, 0.08f, 0.76f, 0.09f, 0.70f, 0.12f, 0.64f, 0.13f, 0.64f, 0.10f),
            ) else emptyList()) + (if (horned) hornPair(if (has("loki")) ColorRole.ACCENT else ColorRole.CLOUD) else emptyList()))
        val jackal = has("anubis")
        val falcon = has("horus|ra")
        if (jackal || falcon) {
            // Animal-headed gods keep the person's eyes and mouth on a jackal (black) or falcon (brown) head.
            drop("hair_cap", "back_hair", "left_brow", "right_brow", "left_cheek", "right_cheek", "beard")
            parts = parts.map { if (it.id == "head") it.copy(fillRole = if (jackal) ColorRole.SHADOW else ColorRole.WOOD) else it }
            if (jackal) insertBefore("head", listOf(
                poly("left_ear", "head", ColorRole.SHADOW, AnimationDrawingPoint(0.433f, 0.07f), false, 0.40f, 0.12f, 0.42f, 0.00f, 0.48f, 0.09f, 0.40f, 0.12f),
                poly("right_ear", "head", ColorRole.SHADOW, AnimationDrawingPoint(0.567f, 0.07f), false, 0.52f, 0.09f, 0.58f, 0.00f, 0.60f, 0.12f, 0.52f, 0.09f),
            ))
            if (has("ra")) insertBefore("head", listOf(AnimationDrawingPartPlan("sun_disc", "head", ellipsePoints(0.50f, 0.06f, 0.075f, 0.06f, 16), true, ColorRole.OUTLINE, ColorRole.RED, AnimationDrawingPoint(0.50f, 0.03f), 0, true)))
            insertAfter("head", if (jackal) listOf(
                AnimationDrawingPartPlan("snout", "head", ellipsePoints(0.50f, 0.255f, 0.06f, 0.045f, 12), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.50f, 0.255f), 0, true),
                dot("nose", 0.50f, 0.232f, 0.012f, ColorRole.OUTLINE, 0).copy(jointId = "head"),
            ) else listOf(poly("beak", "head", ColorRole.ACCENT, AnimationDrawingPoint(0.50f, 0.24f), false, 0.465f, 0.215f, 0.535f, 0.215f, 0.50f, 0.29f, 0.465f, 0.215f)))
        }
        if (has("bastet|sekhmet")) insertBefore("head", listOf(
            poly("left_ear", "head", ColorRole.HAIR, AnimationDrawingPoint(0.403f, 0.08f), false, 0.37f, 0.14f, 0.38f, 0.02f, 0.46f, 0.08f, 0.37f, 0.14f),
            poly("right_ear", "head", ColorRole.HAIR, AnimationDrawingPoint(0.597f, 0.08f), false, 0.54f, 0.08f, 0.62f, 0.02f, 0.63f, 0.14f, 0.54f, 0.08f),
        ))
        if (has("pharaohs?")) {
            drop("hair_cap", "back_hair")
            insertBefore("head", listOf(poly("nemes", "head", ColorRole.ACCENT, AnimationDrawingPoint(0.50f, 0.20f), true, 0.33f, 0.38f, 0.34f, 0.14f, 0.40f, 0.05f, 0.60f, 0.05f, 0.66f, 0.14f, 0.67f, 0.38f, 0.60f, 0.30f, 0.40f, 0.30f, 0.33f, 0.38f)))
            insertAfter("head", listOf(poly("nemes_band", "head", ColorRole.WATER, AnimationDrawingPoint(0.50f, 0.115f), false, 0.37f, 0.10f, 0.63f, 0.10f, 0.635f, 0.13f, 0.365f, 0.13f, 0.37f, 0.10f)))
        }
        if (has("odin")) {
            drop("left_eye", "left_pupil")
            insertAfter("head", listOf(
                AnimationDrawingPartPlan("eye_patch", "head", ellipsePoints(0.445f, 0.195f, 0.033f, 0.03f, 12), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.445f, 0.195f), 0, true),
                line("patch_strap", "head", ColorRole.OUTLINE, 0.36f, 0.15f, 0.445f, 0.18f, 0.64f, 0.13f),
            ))
        }
        // Robe colour for gods whose story gave no colour (the template's FABRIC).
        if (subject.color == ColorRole.FABRIC) {
            val robe = when {
                has("zeus|hera|athena|athene|apollo|ra|horus|osiris|pharaohs?|cleopatra") -> ColorRole.CLOUD
                has("poseidon") -> ColorRole.WATER
                has("hades|anubis") -> ColorRole.SHADOW
                has("loki") -> ColorRole.FOLIAGE
                has("thor|ares") -> ColorRole.RED
                has("odin") -> ColorRole.STONE
                else -> null
            }
            if (robe != null) parts = parts.map { if (it.fillRole == ColorRole.FABRIC) it.copy(fillRole = robe) else it }
        }
        // Emblems of named figures plus what the story puts in their hands ("holding a sword", set by the parser).
        val emblems = listOf(
            "zeus" to "lightning", "poseidon" to "trident", "hades|hermes|ra|horus|anubis|osiris|thoth" to "staff",
            "athena|athene|ares|achilles|valkyries?" to "spear shield", "apollo|orpheus" to "lyre", "artemis" to "bow",
            "hephaestus|thor" to "hammer", "hercules|heracles" to "club", "perseus" to "sword shield", "odin" to "spear",
            "odysseus|ulysses|theseus|jason|tyr|heimdall" to "sword", "prometheus" to "torch", "vikings?" to "axe shield",
        ).filter { has(it.first) }.flatMap { it.second.split(" ") }
        val holding = Regex("""\bholding\b(.*)""", RegexOption.IGNORE_CASE).find(subject.description)?.groupValues?.get(1).orEmpty()
        val held = (emblems + heldKinds.filter { (words, _) -> Regex("""\b(?:$words)\b""", RegexOption.IGNORE_CASE).containsMatchIn(holding) }.map { it.second }).distinct()
        held.firstOrNull { it != "shield" }?.let { item ->
            if (item in setOf("torch", "lightning") && joints.none { it.id == "flame" }) joints += AnimationDrawingJointPlan("flame", "right_forearm", 0.69f, 0.44f)
            insertBefore("right_hand", heldParts(item))
        }
        if ("shield" in held) insertAfter("left_hand", heldParts("shield"))
        val skin = when {
            has("osiris") -> ColorRole.FOLIAGE
            has("zombies?|goblins?|gremlins?|ogres?|trolls?|imps?") -> ColorRole.FOLIAGE
            has("golems?") -> ColorRole.STONE
            has("genies?|djinn|djinni") -> ColorRole.WATER
            has("minotaurs?") -> ColorRole.WOOD
            has("vampires?|dracula") -> ColorRole.HIGHLIGHT
            else -> null
        }
        if (skin != null) parts = parts.map { if (it.fillRole == ColorRole.SKIN) it.copy(fillRole = skin) else it }
        if (has("kings?|queens?|princes?|princess(?:es)?|emperors?|empress(?:es)?|monarchs?|crowned|crown|tiara|zeus|hera|osiris|cleopatra|freyja?|frigg")) {
            insertAfter("hair_cap", listOf(poly("crown", "head", ColorRole.ACCENT, AnimationDrawingPoint(0.50f, 0.06f), false, 0.39f, 0.08f, 0.61f, 0.08f, 0.62f, 0.02f, 0.565f, 0.045f, 0.50f, 0.00f, 0.435f, 0.045f, 0.38f, 0.02f, 0.39f, 0.08f)))
        }
        return c.copy(joints = joints, parts = parts, secondaryJointIds = secondary.distinct())
    }

    /**
     * Every creature drawn with a line eye ("eye", two points) gets a round dark eye with a catch-light on its own
     * `eyes` joint, so animals read better and blink like people (see MotionGeneratorRegistry.isBlinkFrame).
     */
    /**
     * Every eyed creature without a mouth gets one: a thin dark wedge on a `jaw` joint just below and in front of
     * the eye, so animals talk with a moving mouth like people (CONVERSE flaps any `jaw` joint).
     */
    private fun withMouth(c: ConstructedSubjectGeometry): ConstructedSubjectGeometry {
        if (c.joints.any { it.id == "jaw" }) return c
        val eyes = c.joints.firstOrNull { it.id == "eyes" } ?: return c
        val f = if (eyes.bindX >= 0.5f) 1f else -1f // the side the face looks to
        val jx = eyes.bindX + f * 0.01f
        val jy = (eyes.bindY + 0.055f).coerceAtMost(0.95f)
        val wedge = listOf(0f, 0.025f, 0.05f).map { AnimationDrawingPoint(jx + f * it, jy) } + AnimationDrawingPoint(jx + f * 0.05f, jy + 0.004f)
        val mouth = AnimationDrawingPartPlan(
            "mouth_gape", "jaw", wedge, true, ColorRole.OUTLINE, ColorRole.SHADOW,
            AnimationDrawingPoint(jx + f * 0.035f, jy + 0.0013f), (c.parts.maxOfOrNull { it.depthOrder } ?: 0) + 1, true,
        )
        return c.copy(
            joints = c.joints + AnimationDrawingJointPlan("jaw", eyes.parentId ?: "root", jx, jy),
            parts = c.parts + mouth,
            secondaryJointIds = c.secondaryJointIds + "jaw",
        )
    }

    private fun roundEyes(c: ConstructedSubjectGeometry): ConstructedSubjectGeometry {
        val eye = c.parts.firstOrNull { it.id == "eye" && !it.closed } ?: return c
        if (c.joints.any { it.id == "eyes" }) return c
        val cx = eye.points.map { it.x }.average().toFloat()
        val cy = eye.points.map { it.y }.average().toFloat()
        val round = eye.copy(
            jointId = "eyes", points = ellipsePoints(cx, cy, 0.022f, 0.026f, 12), closed = true,
            fillRole = ColorRole.OUTLINE, fillSeed = AnimationDrawingPoint(cx, cy), smooth = true,
        )
        val shine = AnimationDrawingPartPlan(
            "eye_shine", "eyes", ellipsePoints(cx - 0.007f, cy - 0.009f, 0.007f, 0.007f, 8), true,
            ColorRole.CLOUD, ColorRole.CLOUD, AnimationDrawingPoint(cx - 0.007f, cy - 0.009f), eye.depthOrder, true,
        )
        val parts = c.parts.flatMap { if (it === eye) listOf(round, shine) else listOf(it) }
        val joints = c.joints + AnimationDrawingJointPlan("eyes", eye.jointId ?: "root", cx, cy)
        return c.copy(joints = joints, parts = parts)
    }

    /** Ellipse turned by [deg] around its centre (orbits, rings). */
    private fun tiltedEllipse(cx: Float, cy: Float, rx: Float, ry: Float, deg: Float, segments: Int = 24): List<AnimationDrawingPoint> {
        val r = Math.toRadians(deg.toDouble())
        val c = kotlin.math.cos(r).toFloat()
        val sn = kotlin.math.sin(r).toFloat()
        return ellipsePoints(0f, 0f, rx, ry, segments).map { AnimationDrawingPoint(cx + it.x * c - it.y * sn, cy + it.x * sn + it.y * c) }
    }

    private fun dot(id: String, x: Float, y: Float, r: Float, fill: ColorRole, depth: Int) =
        AnimationDrawingPartPlan(id, "root", ellipsePoints(x, y, r, r, 10), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(x, y), depth, true)

    /**
     * Science look on top of the round body, chosen by the story word's style hint: atom = small nucleus with
     * three tilted electron orbits; cell = nucleus; virus = spikes; ringed planet = ring; black hole =
     * glowing disc. The body itself stays the painted ball, so motion and colour rules do not change.
     */
    private fun scienceDetail(hint: String?): List<AnimationDrawingPartPlan> = when (hint) {
        "atom" -> listOf(0f, 60f, 120f).flatMapIndexed { i, deg ->
            val orbit = tiltedEllipse(0.5f, 0.5f, 0.44f, 0.15f, deg)
            listOf(
                AnimationDrawingPartPlan("orbit_$i", "spin", orbit, true, ColorRole.HIGHLIGHT, null, null, 3 + i, true),
                orbit[i * 7].let { e -> dot("electron_$i", e.x.coerceIn(0.05f, 0.95f), e.y.coerceIn(0.05f, 0.95f), 0.035f, ColorRole.WATER, 7).copy(jointId = "spin") },
            )
        } + listOf(dot("nucleus", 0.5f, 0.5f, 0.11f, ColorRole.RED, 6))
        "cell" -> listOf(dot("nucleus", 0.56f, 0.46f, 0.15f, ColorRole.SHADOW, 2), dot("nucleolus", 0.58f, 0.44f, 0.05f, ColorRole.ACCENT, 3))
        "molecule" -> listOf(dot("atom_a", 0.24f, 0.3f, 0.14f, ColorRole.RED, 2), dot("atom_b", 0.76f, 0.3f, 0.14f, ColorRole.RED, 2))
        "virus" -> (0 until 8).map { i ->
            val a = i * Math.PI.toFloat() / 4f
            val cs = kotlin.math.cos(a); val sn = kotlin.math.sin(a)
            AnimationDrawingPartPlan("spike_$i", "root", listOf(AnimationDrawingPoint(0.5f + cs * 0.44f, 0.5f + sn * 0.44f), AnimationDrawingPoint(0.5f + cs * 0.5f, 0.5f + sn * 0.5f)), false, ColorRole.OUTLINE, null, null, 2, false)
        }
        "ringed_planet" -> listOf(AnimationDrawingPartPlan("ring", "root", tiltedEllipse(0.5f, 0.5f, 0.5f, 0.1f, -18f), true, ColorRole.HIGHLIGHT, null, null, 3, true))
        "black_hole" -> listOf(AnimationDrawingPartPlan("accretion_disc", "root", tiltedEllipse(0.5f, 0.5f, 0.5f, 0.12f, -12f), true, ColorRole.ACCENT, null, null, 3, true))
        else -> emptyList()
    }

    /**
     * Round-family subjects that are not round: fire (flame tongues on a `flame` joint that flickers), lab flask
     * (glass with coloured liquid), DNA (double helix on a `helix` joint that turns). Null = ordinary ball.
     */
    private fun shapedBody(hint: String?, color: ColorRole): Pair<List<AnimationDrawingJointPlan>, List<AnimationDrawingPartPlan>>? {
        fun pts(vararg xy: Float) = xy.toList().chunked(2).map { (x, y) -> AnimationDrawingPoint(x, y) }
        fun part(id: String, joint: String, points: List<AnimationDrawingPoint>, fill: ColorRole?, seed: AnimationDrawingPoint?, depth: Int, closed: Boolean = true) =
            AnimationDrawingPartPlan(id, joint, points, closed, ColorRole.OUTLINE, fill, seed, depth, true)
        return when (hint) {
            "fire" -> listOf(
                AnimationDrawingJointPlan("root", null, 0.5f, 0.9f),
                AnimationDrawingJointPlan("flame", "root", 0.5f, 0.86f),
            ) to listOf(
                part("log_a", "root", roundedRectanglePoints(0.14f, 0.84f, 0.80f, 0.95f, 0.45f, 4), ColorRole.WOOD, AnimationDrawingPoint(0.47f, 0.895f), 0),
                part("log_b", "root", roundedRectanglePoints(0.24f, 0.80f, 0.88f, 0.91f, 0.45f, 4), ColorRole.WOOD, AnimationDrawingPoint(0.56f, 0.855f), 1),
                part("flame_outer", "flame", pts(0.22f, 0.86f, 0.18f, 0.60f, 0.32f, 0.38f, 0.36f, 0.52f, 0.50f, 0.06f, 0.62f, 0.44f, 0.70f, 0.30f, 0.82f, 0.58f, 0.78f, 0.86f, 0.22f, 0.86f), ColorRole.RED, AnimationDrawingPoint(0.5f, 0.66f), 2),
                part("flame_inner", "flame", pts(0.36f, 0.86f, 0.34f, 0.68f, 0.46f, 0.40f, 0.52f, 0.58f, 0.60f, 0.50f, 0.66f, 0.70f, 0.64f, 0.86f, 0.36f, 0.86f), ColorRole.ACCENT, AnimationDrawingPoint(0.5f, 0.74f), 3),
            )
            "explosion" -> {
                fun star(r1: Float, r2: Float) = (0 until 24).map { i ->
                    val a = i * Math.PI.toFloat() / 12f
                    val r = if (i % 2 == 0) r1 * (if (i % 4 == 0) 1f else 0.86f) else r2
                    AnimationDrawingPoint(0.5f + r * kotlin.math.cos(a), 0.5f + r * kotlin.math.sin(a))
                }.let { it + it.first() }
                listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f), AnimationDrawingJointPlan("flame", "root", 0.5f, 0.5f)) to listOf(
                    part("burst_outer", "flame", star(0.48f, 0.28f), ColorRole.RED, AnimationDrawingPoint(0.5f, 0.5f), 0),
                    part("burst_inner", "flame", star(0.30f, 0.16f), ColorRole.ACCENT, AnimationDrawingPoint(0.5f, 0.5f), 1),
                    part("smoke", "root", ellipsePoints(0.5f, 0.5f, 0.10f, 0.10f, 12), ColorRole.CLOUD, AnimationDrawingPoint(0.5f, 0.5f), 2),
                )
            }
            "lightning" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f), AnimationDrawingJointPlan("flame", "root", 0.5f, 0.02f)) to listOf(
                part("bolt", "flame", pts(0.56f, 0.02f, 0.30f, 0.50f, 0.48f, 0.50f, 0.36f, 0.98f, 0.74f, 0.40f, 0.55f, 0.40f, 0.72f, 0.02f, 0.56f, 0.02f), ColorRole.ACCENT, AnimationDrawingPoint(0.5f, 0.45f), 0).copy(smooth = false),
            )
            "microscope" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("base", "root", roundedRectanglePoints(0.18f, 0.86f, 0.82f, 0.96f, 0.3f, 3), ColorRole.STONE, AnimationDrawingPoint(0.5f, 0.91f), 0),
                part("arm", "root", pts(0.62f, 0.86f, 0.74f, 0.86f, 0.74f, 0.30f, 0.62f, 0.22f, 0.56f, 0.30f, 0.62f, 0.40f, 0.62f, 0.86f), ColorRole.METAL, AnimationDrawingPoint(0.68f, 0.6f), 1).copy(smooth = false),
                part("stage", "root", roundedRectanglePoints(0.22f, 0.60f, 0.70f, 0.66f, 0.2f, 3), ColorRole.STONE, AnimationDrawingPoint(0.46f, 0.63f), 2),
                part("tube", "root", pts(0.30f, 0.10f, 0.44f, 0.06f, 0.56f, 0.44f, 0.46f, 0.50f, 0.30f, 0.10f), ColorRole.METAL, AnimationDrawingPoint(0.43f, 0.28f), 3).copy(smooth = false),
                part("eyepiece", "root", roundedRectanglePoints(0.26f, 0.02f, 0.44f, 0.10f, 0.3f, 3), ColorRole.OUTLINE, AnimationDrawingPoint(0.35f, 0.06f), 4),
            )
            "axe" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("axe_handle", "root", roundedRectanglePoints(0.44f, 0.06f, 0.56f, 0.97f, 0.4f, 3), ColorRole.WOOD, AnimationDrawingPoint(0.5f, 0.55f), 0),
                part("axe_head", "root", pts(0.52f, 0.08f, 0.88f, 0.02f, 0.98f, 0.19f, 0.88f, 0.36f, 0.52f, 0.28f, 0.52f, 0.08f), color, AnimationDrawingPoint(0.75f, 0.19f), 1).copy(smooth = false),
            )
            "hammer" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("hammer_handle", "root", roundedRectanglePoints(0.44f, 0.18f, 0.56f, 0.97f, 0.4f, 3), ColorRole.WOOD, AnimationDrawingPoint(0.5f, 0.6f), 0),
                part("hammer_head", "root", roundedRectanglePoints(0.08f, 0.03f, 0.92f, 0.22f, 0.15f, 3), color, AnimationDrawingPoint(0.5f, 0.12f), 1),
            )
            "spear" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("spear_shaft", "root", roundedRectanglePoints(0.45f, 0.16f, 0.55f, 0.98f, 0.4f, 3), ColorRole.WOOD, AnimationDrawingPoint(0.5f, 0.57f), 0),
                part("spear_head", "root", pts(0.50f, 0.0f, 0.64f, 0.10f, 0.50f, 0.20f, 0.36f, 0.10f, 0.50f, 0.0f), color, AnimationDrawingPoint(0.5f, 0.1f), 1).copy(smooth = false),
            )
            "wand" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("wand_stick", "root", roundedRectanglePoints(0.45f, 0.10f, 0.55f, 0.97f, 0.4f, 3), ColorRole.WOOD, AnimationDrawingPoint(0.5f, 0.55f), 0),
                part("wand_tip", "root", ellipsePoints(0.5f, 0.07f, 0.16f, 0.05f, 10), ColorRole.HIGHLIGHT, AnimationDrawingPoint(0.5f, 0.07f), 1),
            )
            "shield" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("shield_body", "root", pts(0.08f, 0.05f, 0.92f, 0.05f, 0.92f, 0.46f, 0.50f, 0.97f, 0.08f, 0.46f, 0.08f, 0.05f), color, AnimationDrawingPoint(0.5f, 0.4f), 0).copy(smooth = false),
                part("shield_face", "root", pts(0.18f, 0.13f, 0.82f, 0.13f, 0.82f, 0.44f, 0.50f, 0.85f, 0.18f, 0.44f, 0.18f, 0.13f), ColorRole.RED, AnimationDrawingPoint(0.5f, 0.4f), 1).copy(smooth = false),
                part("shield_boss", "root", ellipsePoints(0.5f, 0.38f, 0.11f, 0.10f, 12), ColorRole.ACCENT, AnimationDrawingPoint(0.5f, 0.38f), 2),
            )
            "sword", "swords", "blade", "blades", "dagger", "daggers", "saber", "sabre", "knife" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("blade", "root", pts(0.46f, 0.04f, 0.54f, 0.04f, 0.56f, 0.66f, 0.44f, 0.66f), ColorRole.METAL, AnimationDrawingPoint(0.5f, 0.35f), 0).copy(smooth = false),
                part("guard", "root", roundedRectanglePoints(0.28f, 0.66f, 0.72f, 0.72f, 0.3f, 3), ColorRole.ACCENT, AnimationDrawingPoint(0.5f, 0.69f), 1),
                part("grip", "root", roundedRectanglePoints(0.46f, 0.72f, 0.54f, 0.92f, 0.4f, 3), ColorRole.WOOD, AnimationDrawingPoint(0.5f, 0.82f), 2),
                part("pommel", "root", ellipsePoints(0.5f, 0.95f, 0.05f, 0.04f, 8), ColorRole.ACCENT, AnimationDrawingPoint(0.5f, 0.95f), 3),
            )
            "book" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("cover", "root", roundedRectanglePoints(0.10f, 0.10f, 0.92f, 0.94f, 0.08f, 3), color, AnimationDrawingPoint(0.5f, 0.5f), 0),
                part("pages", "root", roundedRectanglePoints(0.16f, 0.16f, 0.88f, 0.90f, 0.05f, 3), ColorRole.CLOUD, AnimationDrawingPoint(0.5f, 0.55f), 1),
                part("spine", "root", pts(0.10f, 0.10f, 0.20f, 0.14f, 0.20f, 0.92f, 0.10f, 0.94f), ColorRole.SHADOW, AnimationDrawingPoint(0.15f, 0.5f), 2).copy(smooth = false),
                part("title_line", "root", pts(0.34f, 0.40f, 0.76f, 0.40f), null, null, 3, closed = false),
            )
            "guitar" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("neck", "root", roundedRectanglePoints(0.46f, 0.02f, 0.54f, 0.52f, 0.3f, 3), ColorRole.WOOD, AnimationDrawingPoint(0.5f, 0.28f), 0),
                part("body_upper", "root", ellipsePoints(0.5f, 0.62f, 0.24f, 0.17f, 16), color, AnimationDrawingPoint(0.5f, 0.62f), 1),
                part("body_lower", "root", ellipsePoints(0.5f, 0.80f, 0.32f, 0.17f, 16), color, AnimationDrawingPoint(0.5f, 0.82f), 2),
                part("sound_hole", "root", ellipsePoints(0.5f, 0.72f, 0.07f, 0.05f, 10), ColorRole.OUTLINE, AnimationDrawingPoint(0.5f, 0.72f), 3),
                part("strings", "root", pts(0.5f, 0.04f, 0.5f, 0.84f), null, null, 4, closed = false),
            )
            "phone" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("phone_body", "root", roundedRectanglePoints(0.26f, 0.04f, 0.74f, 0.96f, 0.15f, 4), ColorRole.OUTLINE, AnimationDrawingPoint(0.5f, 0.5f), 0),
                part("screen", "root", roundedRectanglePoints(0.32f, 0.12f, 0.68f, 0.86f, 0.08f, 3), ColorRole.WATER, AnimationDrawingPoint(0.5f, 0.5f), 1),
            )
            "computer" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("monitor", "root", roundedRectanglePoints(0.06f, 0.06f, 0.94f, 0.66f, 0.06f, 3), ColorRole.STONE, AnimationDrawingPoint(0.5f, 0.36f), 0),
                part("screen", "root", roundedRectanglePoints(0.12f, 0.12f, 0.88f, 0.60f, 0.04f, 3), ColorRole.WATER, AnimationDrawingPoint(0.5f, 0.36f), 1),
                part("stand", "root", roundedRectanglePoints(0.42f, 0.66f, 0.58f, 0.82f, 0.2f, 3), ColorRole.STONE, AnimationDrawingPoint(0.5f, 0.74f), 2),
                part("keyboard", "root", roundedRectanglePoints(0.14f, 0.84f, 0.86f, 0.96f, 0.3f, 3), ColorRole.SHADOW, AnimationDrawingPoint(0.5f, 0.9f), 3),
            )
            "flask" -> listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)) to listOf(
                part("glass", "root", pts(0.40f, 0.04f, 0.60f, 0.04f, 0.60f, 0.38f, 0.90f, 0.86f, 0.86f, 0.95f, 0.14f, 0.95f, 0.10f, 0.86f, 0.40f, 0.38f, 0.40f, 0.04f), ColorRole.CLOUD, AnimationDrawingPoint(0.5f, 0.3f), 0),
                part("liquid", "root", pts(0.27f, 0.62f, 0.73f, 0.62f, 0.88f, 0.87f, 0.85f, 0.93f, 0.15f, 0.93f, 0.12f, 0.87f, 0.27f, 0.62f), color, AnimationDrawingPoint(0.5f, 0.8f), 1),
                part("glass_shine", "root", pts(0.45f, 0.10f, 0.45f, 0.34f), null, null, 2, closed = false).copy(strokeRole = ColorRole.HIGHLIGHT),
            )
            "dna" -> {
                val strand = { phase: Float -> (0..16).map { i -> val y = 0.03f + i * 0.0588f; AnimationDrawingPoint(0.5f + 0.38f * kotlin.math.sin(i * 0.785f + phase), y) } }
                val a = strand(0f)
                val b = strand(Math.PI.toFloat())
                listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f), AnimationDrawingJointPlan("helix", "root", 0.5f, 0.5f)) to
                    (listOf(part("strand_a", "helix", a, null, null, 2, closed = false).copy(strokeRole = color), part("strand_b", "helix", b, null, null, 2, closed = false).copy(strokeRole = ColorRole.RED)) +
                        (1 until 16 step 2).map { i -> part("rung_$i", "helix", listOf(a[i], b[i]), null, null, 1, closed = false).copy(strokeRole = ColorRole.HIGHLIGHT, smooth = false) })
            }
            else -> null
        }
    }

    private fun capsule(left: Float, top: Float, right: Float, bottom: Float) = roundedRectanglePoints(left, top, right, bottom, 0.45f, 4)

    /** Closed outline of a thick line through [spine] (snake bodies, tentacles); round-ish ends from the taper. */
    private fun tube(spine: List<AnimationDrawingPoint>, r: Float): List<AnimationDrawingPoint> {
        val side = spine.indices.map { i ->
            val a = spine[maxOf(0, i - 1)]; val b = spine[minOf(spine.size - 1, i + 1)]
            val dx = b.x - a.x; val dy = b.y - a.y; val len = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(1e-4f)
            val w = r * (0.35f + 0.65f * sin(PI.toFloat() * (i + 0.5f) / spine.size))
            Pair(AnimationDrawingPoint(spine[i].x - dy / len * w, spine[i].y + dx / len * w), AnimationDrawingPoint(spine[i].x + dy / len * w, spine[i].y - dx / len * w))
        }
        val ring = side.map { it.first } + side.reversed().map { it.second }
        return ring + ring.first()
    }

    /** Story-driven clothing for the human rig; each item is its own editable contour. */
    private class HumanOutfit(val dress: Boolean, val cape: Boolean, val beard: Boolean, val hat: Boolean, val whiteBeard: Boolean = true) {
        fun skirt(role: ColorRole) = if (!dress) emptyList() else listOf(
            AnimationDrawingPartPlan("skirt", "torso", listOf(
                AnimationDrawingPoint(0.375f, 0.57f), AnimationDrawingPoint(0.625f, 0.57f), AnimationDrawingPoint(0.70f, 0.80f),
                AnimationDrawingPoint(0.50f, 0.815f), AnimationDrawingPoint(0.30f, 0.80f), AnimationDrawingPoint(0.375f, 0.57f),
            ), true, ColorRole.OUTLINE, role, AnimationDrawingPoint(0.50f, 0.70f), 0, true),
        )
        // The cape hangs from its own joint at the shoulders and trails behind when the body moves (follow-through).
        fun cape() = if (!cape) emptyList() else listOf(
            AnimationDrawingPartPlan("cape", "cape", listOf(
                AnimationDrawingPoint(0.37f, 0.34f), AnimationDrawingPoint(0.63f, 0.34f), AnimationDrawingPoint(0.70f, 0.60f),
                AnimationDrawingPoint(0.74f, 0.78f), AnimationDrawingPoint(0.50f, 0.74f), AnimationDrawingPoint(0.26f, 0.78f),
                AnimationDrawingPoint(0.30f, 0.60f), AnimationDrawingPoint(0.37f, 0.34f),
            ), true, ColorRole.OUTLINE, ColorRole.RED, AnimationDrawingPoint(0.50f, 0.60f), 0, true),
        )
        fun beard() = if (!beard) emptyList() else listOf(
            AnimationDrawingPartPlan("beard", "head", listOf(
                AnimationDrawingPoint(0.40f, 0.22f), AnimationDrawingPoint(0.60f, 0.22f), AnimationDrawingPoint(0.58f, 0.32f),
                AnimationDrawingPoint(0.50f, 0.40f), AnimationDrawingPoint(0.42f, 0.32f), AnimationDrawingPoint(0.40f, 0.22f),
            ), true, ColorRole.OUTLINE, if (whiteBeard) ColorRole.CLOUD else ColorRole.HAIR, AnimationDrawingPoint(0.50f, 0.29f), 0, true),
        )
        fun hat(role: ColorRole) = if (!hat) emptyList() else listOf(
            AnimationDrawingPartPlan("hat", "head", listOf(
                AnimationDrawingPoint(0.30f, 0.11f), AnimationDrawingPoint(0.70f, 0.11f), AnimationDrawingPoint(0.58f, 0.07f),
                AnimationDrawingPoint(0.56f, -0.06f), AnimationDrawingPoint(0.66f, -0.10f), AnimationDrawingPoint(0.46f, 0.07f),
                AnimationDrawingPoint(0.30f, 0.11f),
            ).map { AnimationDrawingPoint(it.x, it.y.coerceAtLeast(0f)) }, true, ColorRole.OUTLINE, role, AnimationDrawingPoint(0.50f, 0.08f), 0, false),
        )

        companion object {
            private fun has(text: String, words: String) = Regex("""\b($words)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            fun from(subject: AnimationSceneCardSubject): HumanOutfit {
                val t = lookText(subject)
                val wizard = has(t, "wizard|sorcerer|sorceress|enchantress|witch|mage")
                val gnome = has(t, "gnomes?|leprechauns?")
                return HumanOutfit(
                    // Gods wear long robes (drawn with the skirt shape).
                    dress = has(t, "dress|skirt|gown|princess|queen|robes?|togas?|tunics?|goddess(?:es)?|athena|athene|artemis|aphrodite|hera|demeter|persephone|pandora|freyja?|frigg|cleopatra|zeus|poseidon|hades|apollo|dionysus|osiris|ra|horus|anubis|thoth|bastet|sekhmet|pharaohs?"),
                    cape = has(t, "cape|cloak|hero|superhero|knight|prince|princess|king|queen|vampires?|dracula|thor|loki|odin|perseus|achilles|heimdall|valkyries?|hercules|heracles|theseus|tyr|baldur|balder") || wizard,
                    beard = has(t, "beard|bearded|grandpa|grandfather|old\\s+man|elder|dwarfs?|dwarves|gnomes?|leprechauns?|zeus|poseidon|hades|odin|thor|hephaestus|prometheus|atlas|osiris|odysseus|ulysses|daedalus|vikings?|tyr") || (wizard && !has(t, "witch|sorceress|enchantress")),
                    hat = wizard || gnome,
                    whiteBeard = !has(t, "thor|vikings?|odysseus|ulysses|hephaestus|osiris|tyr|dwarfs?|dwarves|leprechauns?"),
                )
            }
        }
    }

    /**
     * The words that describe this one person: their name plus the phrase around it in the description
     * ("an old wizard", "girl in a red cape"), so "a boy talks to a girl" does not give the boy the girl's hair.
     * Falls back to the whole description when the name is not in it (e.g. a model-written description).
     */
    internal fun lookText(subject: AnimationSceneCardSubject): String {
        val desc = "${subject.description} ${subject.styleHint.orEmpty()}"
        val m = Regex("""((?:\b[a-z-]+\s+){0,3})\b${Regex.escape(subject.name)}\b((?:\s+(?:with|in|wearing)\s+(?:a\s+|an\s+|the\s+|his\s+|her\s+)?[a-z-]+(?:\s+[a-z-]+)?)?)""", RegexOption.IGNORE_CASE).find(desc)
            ?: return "${subject.name} $desc"
        // Leading words stop at a verb-ish boundary: keep only what follows the last article.
        val lead = m.groupValues[1].split(Regex("""\b(?:a|an|the|and|to|with)\s+""", RegexOption.IGNORE_CASE)).last()
        return "$lead${subject.name}${m.groupValues[2]}"
    }

    private val longHairWords = Regex("""\b(girl|woman|lady|princess|queen|mother|mom|mum|grandma|sister|daughter|aunt|fairy|mermaid|nymph|sorceress|enchantress|goddess|athena|athene|artemis|aphrodite|hera|demeter|persephone|pandora|freyja?|frigg|valkyries?|cleopatra|bastet|sekhmet|nurse|heroine|cowgirl|she|her)\b""", RegexOption.IGNORE_CASE)

    /** Hair mass behind the head: shoulder-length for feminine descriptions, a short crown otherwise. */
    private fun backHairPart(subject: AnimationSceneCardSubject): AnimationDrawingPartPlan {
        val long = longHairWords.containsMatchIn(lookText(subject))
        val points = if (long) {
            listOf(
                AnimationDrawingPoint(0.50f, 0.045f), AnimationDrawingPoint(0.62f, 0.07f), AnimationDrawingPoint(0.67f, 0.16f),
                AnimationDrawingPoint(0.68f, 0.28f), AnimationDrawingPoint(0.66f, 0.37f), AnimationDrawingPoint(0.58f, 0.35f),
                AnimationDrawingPoint(0.50f, 0.31f), AnimationDrawingPoint(0.42f, 0.35f), AnimationDrawingPoint(0.34f, 0.37f),
                AnimationDrawingPoint(0.32f, 0.28f), AnimationDrawingPoint(0.33f, 0.16f), AnimationDrawingPoint(0.38f, 0.07f),
                AnimationDrawingPoint(0.50f, 0.045f),
            )
        } else {
            ellipsePoints(0.50f, 0.165f, 0.15f, 0.12f, 18)
        }
        return AnimationDrawingPartPlan("back_hair", if (long) "hair" else "head", points, true, ColorRole.OUTLINE, ColorRole.HAIR, AnimationDrawingPoint(0.50f, 0.09f), 10, true)
    }

    private fun buildAnimal(subject: AnimationSceneCardSubject): ConstructedSubjectGeometry {
        val desc = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
        val col = subject.color
        return when {
            Regex("""\b(ghosts?|phantoms?|spectres?|specters?|wraiths?|poltergeists?)\b""").containsMatchIn(desc) -> {
                // Ghost: a sheet whose wavy hem ripples (`ripples` joint) and stops above the box bottom, so it hovers.
                // Stub arms wave and dance; round eyes blink; withMouth adds a talking mouth.
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.50f, 0.50f),
                    AnimationDrawingJointPlan("ripples", "root", 0.50f, 0.40f),
                    AnimationDrawingJointPlan("eyes", "ripples", 0.56f, 0.30f),
                    AnimationDrawingJointPlan("left_arm", "ripples", 0.22f, 0.46f),
                    AnimationDrawingJointPlan("right_arm", "ripples", 0.78f, 0.46f),
                )
                val parts = listOf(
                    poly("left_arm", "left_arm", col, AnimationDrawingPoint(0.16f, 0.50f), true, 0.24f, 0.42f, 0.10f, 0.48f, 0.12f, 0.56f, 0.24f, 0.54f, 0.24f, 0.42f),
                    poly("right_arm", "right_arm", col, AnimationDrawingPoint(0.84f, 0.50f), true, 0.76f, 0.42f, 0.90f, 0.48f, 0.88f, 0.56f, 0.76f, 0.54f, 0.76f, 0.42f),
                    poly(
                        "sheet", "ripples", col, AnimationDrawingPoint(0.50f, 0.40f), true,
                        0.20f, 0.74f, 0.19f, 0.40f, 0.28f, 0.16f, 0.50f, 0.08f, 0.72f, 0.16f, 0.81f, 0.40f, 0.80f, 0.74f,
                        0.73f, 0.68f, 0.66f, 0.76f, 0.58f, 0.68f, 0.50f, 0.76f, 0.42f, 0.68f, 0.34f, 0.76f, 0.27f, 0.68f, 0.20f, 0.74f,
                    ),
                ) + listOf(0.49f, 0.63f).flatMapIndexed { i, ex ->
                    listOf(
                        AnimationDrawingPartPlan("eye_$i", "eyes", ellipsePoints(ex, 0.30f, 0.032f, 0.045f, 12), true, ColorRole.OUTLINE, ColorRole.OUTLINE, AnimationDrawingPoint(ex, 0.30f), 0, true),
                        dot("eye_shine_$i", ex - 0.01f, 0.285f, 0.009f, ColorRole.CLOUD, 0).copy(jointId = "eyes"),
                    )
                }
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts.mapIndexed { i, p -> p.copy(depthOrder = i) }, "ghost", 0.96f, listOf("left_arm", "right_arm"))
            }
            Regex("""\belephants?\b""").containsMatchIn(desc) -> {
                // Elephant: heavy body, pillar legs, big ear and a curling trunk on the head joint.
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.48f, 0.54f),
                    AnimationDrawingJointPlan("head", "root", 0.72f, 0.40f),
                    AnimationDrawingJointPlan("tail", "root", 0.16f, 0.46f),
                    AnimationDrawingJointPlan("back_leg", "root", 0.30f, 0.66f),
                    AnimationDrawingJointPlan("front_leg", "root", 0.62f, 0.66f),
                )
                val grey = if (col == ColorRole.WOOD) ColorRole.STONE else col
                val parts = listOf(
                    AnimationDrawingPartPlan("tail", "tail", listOf(AnimationDrawingPoint(0.16f, 0.46f), AnimationDrawingPoint(0.11f, 0.58f), AnimationDrawingPoint(0.10f, 0.68f)), false, ColorRole.OUTLINE, null, null, 0, true),
                    AnimationDrawingPartPlan("back_leg", "back_leg", capsule(0.22f, 0.60f, 0.36f, 0.96f), true, ColorRole.OUTLINE, grey, AnimationDrawingPoint(0.29f, 0.80f), 1, false),
                    AnimationDrawingPartPlan("front_leg", "front_leg", capsule(0.55f, 0.60f, 0.69f, 0.96f), true, ColorRole.OUTLINE, grey, AnimationDrawingPoint(0.62f, 0.80f), 2, false),
                    AnimationDrawingPartPlan("body", "root", ellipsePoints(0.44f, 0.50f, 0.30f, 0.20f, 20), true, ColorRole.OUTLINE, grey, AnimationDrawingPoint(0.44f, 0.50f), 3, true),
                    AnimationDrawingPartPlan("head", "head", ellipsePoints(0.76f, 0.36f, 0.13f, 0.14f, 16), true, ColorRole.OUTLINE, grey, AnimationDrawingPoint(0.76f, 0.36f), 4, true),
                    AnimationDrawingPartPlan("trunk", "head", listOf(
                        AnimationDrawingPoint(0.82f, 0.40f), AnimationDrawingPoint(0.90f, 0.42f), AnimationDrawingPoint(0.93f, 0.60f), AnimationDrawingPoint(0.97f, 0.74f),
                        AnimationDrawingPoint(0.93f, 0.78f), AnimationDrawingPoint(0.88f, 0.64f), AnimationDrawingPoint(0.84f, 0.50f), AnimationDrawingPoint(0.82f, 0.40f),
                    ), true, ColorRole.OUTLINE, grey, AnimationDrawingPoint(0.89f, 0.55f), 5, true),
                    AnimationDrawingPartPlan("ear_big", "head", ellipsePoints(0.68f, 0.38f, 0.09f, 0.13f, 14), true, ColorRole.OUTLINE, grey, AnimationDrawingPoint(0.68f, 0.38f), 6, true),
                    AnimationDrawingPartPlan("tusk", "head", listOf(AnimationDrawingPoint(0.84f, 0.46f), AnimationDrawingPoint(0.88f, 0.52f), AnimationDrawingPoint(0.84f, 0.50f), AnimationDrawingPoint(0.84f, 0.46f)), true, ColorRole.OUTLINE, ColorRole.CLOUD, AnimationDrawingPoint(0.853f, 0.49f), 7, false),
                    AnimationDrawingPartPlan("eye", "head", listOf(AnimationDrawingPoint(0.79f, 0.32f), AnimationDrawingPoint(0.79f, 0.34f)), false, ColorRole.OUTLINE, null, null, 8, false),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "elephant", 0.96f, listOf("front_leg", "back_leg", "tail"))
            }
            Regex("""\b(snakes?|serpent|cobra|python|worms?|eel|hydras?)\b""").containsMatchIn(desc) -> {
                // Snake: an S-curved tube; the back half rides the tail joint so it wiggles and settles.
                val joints = listOf(AnimationDrawingJointPlan("root", null, 0.55f, 0.80f), AnimationDrawingJointPlan("tail", "root", 0.45f, 0.80f))
                val front = tube((0..8).map { i -> val x = 0.45f + i * 0.05f; AnimationDrawingPoint(x, 0.80f - 0.07f * sin((x - 0.45f) * 9f)) }, 0.09f)
                val back = tube((0..8).map { i -> val x = 0.05f + i * 0.05f; AnimationDrawingPoint(x, 0.80f + 0.07f * sin((0.45f - x) * 9f)) }, 0.08f)
                val parts = listOf(
                    AnimationDrawingPartPlan("tail", "tail", back, true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.25f, 0.80f + 0.07f * sin(1.8f)), 0, true),
                    AnimationDrawingPartPlan("body", "root", front, true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.65f, 0.80f - 0.07f * sin(1.8f)), 1, true),
                    AnimationDrawingPartPlan("head", "root", ellipsePoints(0.88f, 0.70f, 0.08f, 0.06f, 14), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.88f, 0.70f), 2, true),
                    AnimationDrawingPartPlan("tongue", "root", listOf(AnimationDrawingPoint(0.96f, 0.71f), AnimationDrawingPoint(0.99f, 0.72f), AnimationDrawingPoint(1.0f, 0.70f)), false, ColorRole.RED, null, null, 3, false),
                    AnimationDrawingPartPlan("eye", "root", listOf(AnimationDrawingPoint(0.90f, 0.67f), AnimationDrawingPoint(0.90f, 0.69f)), false, ColorRole.OUTLINE, null, null, 4, false),
                )
                // Hydra: two more necks rise from the coils behind the body, each with its own head.
                val heads = if (!Regex("""\bhydras?\b""").containsMatchIn(desc)) emptyList() else listOf(0.62f to 0.36f, 0.76f to 0.22f).flatMapIndexed { i, (hx, hy) ->
                    val spine = (0..6).map { k -> val t = k / 6f; AnimationDrawingPoint(hx - 0.06f + 0.06f * t + 0.03f * sin(t * 6f), 0.80f + (hy - 0.80f) * t) }
                    listOf(
                        AnimationDrawingPartPlan("neck_$i", "root", tube(spine, 0.07f), true, ColorRole.OUTLINE, col, spine[3], 0, true),
                        AnimationDrawingPartPlan("head_$i", "root", ellipsePoints(hx + 0.03f, hy, 0.07f, 0.05f, 12), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(hx + 0.03f, hy), 0, true),
                        dot("eye_$i", hx + 0.05f, hy - 0.015f, 0.012f, ColorRole.OUTLINE, 0),
                    )
                }
                val all = (parts.take(1) + heads + parts.drop(1)).mapIndexed { i, p -> p.copy(depthOrder = i) }
                ConstructedSubjectGeometry(subject.width, subject.height, joints, all, "snake", 0.88f, listOf("tail"))
            }
            Regex("""\b(octopus|squid)\b""").containsMatchIn(desc) -> {
                // Octopus: round head, four wavy tentacles on the tail joint (they trail and settle).
                val joints = listOf(AnimationDrawingJointPlan("root", null, 0.50f, 0.50f), AnimationDrawingJointPlan("tail", "root", 0.50f, 0.58f))
                val arms = (0 until 4).map { k ->
                    val x0 = 0.32f + k * 0.12f
                    AnimationDrawingPartPlan("tentacle_$k", "tail", tube((0..6).map { i -> AnimationDrawingPoint(x0 + (x0 - 0.5f) * i * 0.12f + 0.03f * sin(i * 1.4f + k), 0.56f + i * 0.065f) }, 0.035f),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(x0 + (x0 - 0.5f) * 0.36f + 0.03f * sin(4.2f + k), 0.755f), k, true)
                }
                val parts = arms + listOf(
                    AnimationDrawingPartPlan("head", "root", ellipsePoints(0.50f, 0.36f, 0.22f, 0.24f, 20), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.50f, 0.36f), 4, true),
                    AnimationDrawingPartPlan("eye", "root", listOf(AnimationDrawingPoint(0.56f, 0.40f), AnimationDrawingPoint(0.56f, 0.42f)), false, ColorRole.OUTLINE, null, null, 5, false),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "octopus", 0.95f, listOf("tail"))
            }
            Regex("""\b(butterfly|moth|monarch|dragonfly)\b""").containsMatchIn(desc) -> {
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.50f, 0.52f),
                    AnimationDrawingJointPlan("left_wing", "root", 0.48f, 0.50f),
                    AnimationDrawingJointPlan("right_wing", "root", 0.52f, 0.50f),
                )
                val parts = listOf(
                    AnimationDrawingPartPlan(
                        "left_upper_wing", "left_wing",
                        ellipsePoints(0.28f, 0.36f, 0.20f, 0.16f, 14),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.28f, 0.36f), 0, true,
                    ),
                    AnimationDrawingPartPlan(
                        "left_lower_wing", "left_wing",
                        ellipsePoints(0.32f, 0.62f, 0.15f, 0.13f, 12),
                        true, ColorRole.OUTLINE, ColorRole.HIGHLIGHT, AnimationDrawingPoint(0.32f, 0.62f), 1, true,
                    ),
                    AnimationDrawingPartPlan(
                        "right_upper_wing", "right_wing",
                        ellipsePoints(0.72f, 0.36f, 0.20f, 0.16f, 14),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.72f, 0.36f), 2, true,
                    ),
                    AnimationDrawingPartPlan(
                        "right_lower_wing", "right_wing",
                        ellipsePoints(0.68f, 0.62f, 0.15f, 0.13f, 12),
                        true, ColorRole.OUTLINE, ColorRole.HIGHLIGHT, AnimationDrawingPoint(0.68f, 0.62f), 3, true,
                    ),
                    AnimationDrawingPartPlan(
                        "thorax", "root",
                        ellipsePoints(0.50f, 0.52f, 0.045f, 0.22f, 12),
                        true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.50f, 0.52f), 4, true,
                    ),
                    AnimationDrawingPartPlan(
                        "antenna_l", "root",
                        listOf(AnimationDrawingPoint(0.49f, 0.30f), AnimationDrawingPoint(0.42f, 0.16f)),
                        false, ColorRole.OUTLINE, null, null, 5, false,
                    ),
                    AnimationDrawingPartPlan(
                        "antenna_r", "root",
                        listOf(AnimationDrawingPoint(0.51f, 0.30f), AnimationDrawingPoint(0.58f, 0.16f)),
                        false, ColorRole.OUTLINE, null, null, 6, false,
                    ),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "butterfly", 0.76f, listOf("left_wing", "right_wing"))
            }
            Regex("""\b(bird|sparrow|robin|crow|eagle|owl|pigeon|dove|duck|parrot|phoenix|firebirds?)\b""").containsMatchIn(desc) -> {
                // Phoenix: the bird body plus a tail of fire that flickers on a `flame` joint, and a flame crest.
                val phoenix = Regex("""\b(phoenix|firebirds?)\b""").containsMatchIn(desc)
                val fire = if (!phoenix) emptyList() else listOf(
                    poly("tail_flame", "flame", ColorRole.RED, AnimationDrawingPoint(0.14f, 0.56f), true, 0.26f, 0.52f, 0.12f, 0.40f, 0.02f, 0.30f, 0.08f, 0.46f, 0.00f, 0.56f, 0.10f, 0.62f, 0.04f, 0.76f, 0.26f, 0.62f, 0.26f, 0.52f),
                    poly("tail_flame_core", "flame", ColorRole.ACCENT, AnimationDrawingPoint(0.18f, 0.57f), true, 0.26f, 0.54f, 0.14f, 0.48f, 0.10f, 0.56f, 0.16f, 0.60f, 0.12f, 0.68f, 0.26f, 0.60f, 0.26f, 0.54f),
                    poly("crest", "root", ColorRole.ACCENT, AnimationDrawingPoint(0.72f, 0.30f), true, 0.66f, 0.34f, 0.64f, 0.22f, 0.70f, 0.28f, 0.72f, 0.18f, 0.76f, 0.27f, 0.80f, 0.22f, 0.79f, 0.35f, 0.66f, 0.34f),
                )
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.50f, 0.56f),
                    // Two-bone wings: shoulder -> wrist, so the outer feathers lag each stroke.
                    AnimationDrawingJointPlan("left_wing", "root", 0.46f, 0.48f),
                    AnimationDrawingJointPlan("left_wingtip", "left_wing", 0.35f, 0.34f),
                    AnimationDrawingJointPlan("right_wing", "root", 0.54f, 0.48f),
                    AnimationDrawingJointPlan("right_wingtip", "right_wing", 0.56f, 0.33f),
                )
                val parts = listOf(
                    AnimationDrawingPartPlan(
                        "left_wing", "left_wing",
                        listOf(AnimationDrawingPoint(0.46f, 0.48f), AnimationDrawingPoint(0.33f, 0.31f), AnimationDrawingPoint(0.37f, 0.40f), AnimationDrawingPoint(0.38f, 0.51f), AnimationDrawingPoint(0.46f, 0.48f)),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.39f, 0.44f), 0, false,
                    ),
                    AnimationDrawingPartPlan(
                        "left_wingtip", "left_wingtip",
                        listOf(AnimationDrawingPoint(0.37f, 0.35f), AnimationDrawingPoint(0.22f, 0.18f), AnimationDrawingPoint(0.29f, 0.36f), AnimationDrawingPoint(0.36f, 0.42f), AnimationDrawingPoint(0.37f, 0.35f)),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.31f, 0.33f), 0, false,
                    ),
                    AnimationDrawingPartPlan(
                        "tail_feather", "root",
                        listOf(AnimationDrawingPoint(0.24f, 0.56f), AnimationDrawingPoint(0.08f, 0.46f), AnimationDrawingPoint(0.10f, 0.64f), AnimationDrawingPoint(0.24f, 0.56f)),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.14f, 0.55f), 1, false,
                    ),
                    AnimationDrawingPartPlan("body", "root", ellipsePoints(0.48f, 0.58f, 0.25f, 0.16f, 18), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.48f, 0.58f), 2, true),
                    AnimationDrawingPartPlan("head", "root", ellipsePoints(0.73f, 0.44f, 0.12f, 0.12f, 16), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.73f, 0.44f), 3, true),
                    AnimationDrawingPartPlan(
                        "beak", "root",
                        listOf(AnimationDrawingPoint(0.84f, 0.41f), AnimationDrawingPoint(0.96f, 0.45f), AnimationDrawingPoint(0.84f, 0.49f), AnimationDrawingPoint(0.84f, 0.41f)),
                        true, ColorRole.OUTLINE, ColorRole.ACCENT, AnimationDrawingPoint(0.88f, 0.45f), 4, false,
                    ),
                    AnimationDrawingPartPlan("eye", "root", listOf(AnimationDrawingPoint(0.76f, 0.41f), AnimationDrawingPoint(0.76f, 0.43f)), false, ColorRole.OUTLINE, null, null, 5, false),
                    AnimationDrawingPartPlan(
                        "right_wing", "right_wing",
                        listOf(AnimationDrawingPoint(0.44f, 0.50f), AnimationDrawingPoint(0.54f, 0.31f), AnimationDrawingPoint(0.60f, 0.34f), AnimationDrawingPoint(0.62f, 0.52f), AnimationDrawingPoint(0.44f, 0.50f)),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.56f, 0.44f), 6, false,
                    ),
                    AnimationDrawingPartPlan(
                        "right_wingtip", "right_wingtip",
                        listOf(AnimationDrawingPoint(0.53f, 0.35f), AnimationDrawingPoint(0.58f, 0.14f), AnimationDrawingPoint(0.63f, 0.30f), AnimationDrawingPoint(0.60f, 0.38f), AnimationDrawingPoint(0.53f, 0.35f)),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.59f, 0.29f), 6, false,
                    ),
                    AnimationDrawingPartPlan("leg_l", "root", listOf(AnimationDrawingPoint(0.44f, 0.74f), AnimationDrawingPoint(0.44f, 0.90f)), false, ColorRole.OUTLINE, null, null, 7, false),
                    AnimationDrawingPartPlan("leg_r", "root", listOf(AnimationDrawingPoint(0.54f, 0.74f), AnimationDrawingPoint(0.54f, 0.90f)), false, ColorRole.OUTLINE, null, null, 8, false),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, joints + if (phoenix) listOf(AnimationDrawingJointPlan("flame", "root", 0.24f, 0.56f)) else emptyList(), fire + parts, "bird", 0.90f, listOf("left_wing", "right_wing", "left_wingtip", "right_wingtip"))
            }
            Regex("""\b(fish|goldfish|shark|whale|salmon)\b""").containsMatchIn(desc) -> {
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.54f, 0.50f),
                    AnimationDrawingJointPlan("tail", "root", 0.26f, 0.50f),
                )
                val parts = listOf(
                    AnimationDrawingPartPlan(
                        "tail_fin", "tail",
                        listOf(AnimationDrawingPoint(0.28f, 0.50f), AnimationDrawingPoint(0.08f, 0.26f), AnimationDrawingPoint(0.08f, 0.74f), AnimationDrawingPoint(0.28f, 0.50f)),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.15f, 0.50f), 0, false,
                    ),
                    AnimationDrawingPartPlan(
                        "dorsal_fin", "root",
                        listOf(AnimationDrawingPoint(0.44f, 0.30f), AnimationDrawingPoint(0.56f, 0.14f), AnimationDrawingPoint(0.64f, 0.30f), AnimationDrawingPoint(0.44f, 0.30f)),
                        true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.55f, 0.25f), 1, false,
                    ),
                    AnimationDrawingPartPlan("body", "root", ellipsePoints(0.56f, 0.50f, 0.34f, 0.22f, 20), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.56f, 0.50f), 2, true),
                    AnimationDrawingPartPlan("eye", "root", listOf(AnimationDrawingPoint(0.76f, 0.44f), AnimationDrawingPoint(0.76f, 0.46f)), false, ColorRole.OUTLINE, null, null, 3, false),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "fish", 0.74f, listOf("tail"))
            }
            Regex("""\b(rabbit|bunny|hare)\b""").containsMatchIn(desc) -> {
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.50f, 0.65f),
                    AnimationDrawingJointPlan("head", "root", 0.70f, 0.48f),
                    AnimationDrawingJointPlan("ears", "head", 0.70f, 0.37f),
                    AnimationDrawingJointPlan("back_leg", "root", 0.34f, 0.74f),
                    AnimationDrawingJointPlan("front_leg", "root", 0.62f, 0.74f),
                )
                val parts = listOf(
                    AnimationDrawingPartPlan("tail", "root", ellipsePoints(0.19f, 0.64f, 0.07f, 0.07f, 12), true, ColorRole.OUTLINE, ColorRole.HIGHLIGHT, AnimationDrawingPoint(0.19f, 0.64f), 0, true),
                    AnimationDrawingPartPlan("back_leg", "back_leg", ellipsePoints(0.36f, 0.84f, 0.12f, 0.10f, 12), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.36f, 0.84f), 1, true),
                    AnimationDrawingPartPlan("front_leg", "front_leg", capsule(0.58f, 0.72f, 0.68f, 0.94f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.63f, 0.83f), 2, false),
                    AnimationDrawingPartPlan("body", "root", ellipsePoints(0.46f, 0.66f, 0.24f, 0.18f, 18), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.46f, 0.66f), 3, true),
                    AnimationDrawingPartPlan("ear_l", "ears", ellipsePoints(0.66f, 0.22f, 0.05f, 0.17f, 12), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.66f, 0.22f), 4, true),
                    AnimationDrawingPartPlan("ear_r", "ears", ellipsePoints(0.74f, 0.22f, 0.05f, 0.17f, 12), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.74f, 0.22f), 5, true),
                    AnimationDrawingPartPlan("head", "head", ellipsePoints(0.71f, 0.48f, 0.13f, 0.12f, 16), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.71f, 0.48f), 6, true),
                    AnimationDrawingPartPlan("eye", "head", listOf(AnimationDrawingPoint(0.76f, 0.45f), AnimationDrawingPoint(0.76f, 0.47f)), false, ColorRole.OUTLINE, null, null, 7, false),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "rabbit", 0.94f, listOf("front_leg", "back_leg"))
            }
            Regex("""\b(horse|pony|deer|pegasus|unicorns?|centaurs?)\b""").containsMatchIn(desc) -> {
                // Myth horses share this body: pegasus adds feathered wings, unicorn a golden horn (both a mane),
                // centaur swaps the neck and head for a person's upper body that turns at the waist.
                val winged = Regex("""\b(pegasus|winged)\b""").containsMatchIn(desc)
                val unicorn = Regex("""\bunicorns?\b""").containsMatchIn(desc)
                val centaur = Regex("""\bcentaurs?\b""").containsMatchIn(desc)
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.48f, 0.54f),
                    if (centaur) AnimationDrawingJointPlan("head", "root", 0.68f, 0.46f) else AnimationDrawingJointPlan("head", "root", 0.70f, 0.34f),
                    AnimationDrawingJointPlan("tail", "root", 0.20f, 0.50f),
                    AnimationDrawingJointPlan("back_leg", "root", 0.28f, 0.62f),
                    AnimationDrawingJointPlan("front_leg", "root", 0.64f, 0.62f),
                ) + (if (winged) listOf(AnimationDrawingJointPlan("wings", "root", 0.44f, 0.40f)) else emptyList()) +
                    (if (winged || unicorn) listOf(AnimationDrawingJointPlan("hair", "head", 0.72f, 0.20f)) else emptyList()) +
                    (if (centaur) listOf(AnimationDrawingJointPlan("jaw", "head", 0.69f, 0.185f)) else emptyList())
                val wings = if (winged) featherWings(0.44f, 0.40f, ColorRole.STONE, col) else null
                val head = if (centaur) listOf(
                    poly("torso", "head", ColorRole.FABRIC, AnimationDrawingPoint(0.68f, 0.36f), true, 0.60f, 0.48f, 0.62f, 0.26f, 0.68f, 0.23f, 0.74f, 0.26f, 0.76f, 0.48f, 0.60f, 0.48f),
                    AnimationDrawingPartPlan("person_head", "head", ellipsePoints(0.69f, 0.13f, 0.075f, 0.085f, 14), true, ColorRole.OUTLINE, ColorRole.SKIN, AnimationDrawingPoint(0.69f, 0.13f), 0, true),
                    poly("hair_cap", "head", ColorRole.HAIR, AnimationDrawingPoint(0.69f, 0.075f), true, 0.615f, 0.14f, 0.63f, 0.07f, 0.69f, 0.04f, 0.75f, 0.07f, 0.765f, 0.12f, 0.72f, 0.09f, 0.66f, 0.10f, 0.615f, 0.14f),
                    AnimationDrawingPartPlan("arm", "head", capsule(0.71f, 0.27f, 0.79f, 0.42f), true, ColorRole.OUTLINE, ColorRole.SKIN, AnimationDrawingPoint(0.75f, 0.345f), 0, true),
                    AnimationDrawingPartPlan("eye", "head", listOf(AnimationDrawingPoint(0.71f, 0.12f), AnimationDrawingPoint(0.71f, 0.135f)), false, ColorRole.OUTLINE, null, null, 0, false),
                    // Own small mouth: withMouth's default would poke past the smaller person head.
                    AnimationDrawingPartPlan("mouth_gape", "jaw", listOf(AnimationDrawingPoint(0.69f, 0.185f), AnimationDrawingPoint(0.71f, 0.185f), AnimationDrawingPoint(0.73f, 0.185f), AnimationDrawingPoint(0.73f, 0.189f)), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.715f, 0.1863f), 0, true),
                ) else listOfNotNull(
                    AnimationDrawingPartPlan("neck", "head", listOf(AnimationDrawingPoint(0.62f, 0.46f), AnimationDrawingPoint(0.72f, 0.22f), AnimationDrawingPoint(0.81f, 0.26f), AnimationDrawingPoint(0.72f, 0.50f)), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.71f, 0.36f), 4, false),
                    if (winged || unicorn) poly("mane", "hair", ColorRole.HAIR, AnimationDrawingPoint(0.67f, 0.30f), true, 0.62f, 0.44f, 0.60f, 0.36f, 0.64f, 0.28f, 0.68f, 0.21f, 0.74f, 0.17f, 0.78f, 0.20f, 0.72f, 0.24f, 0.68f, 0.32f, 0.66f, 0.40f, 0.62f, 0.44f) else null,
                    AnimationDrawingPartPlan("head", "head", ellipsePoints(0.81f, 0.24f, 0.12f, 0.08f, 14), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.81f, 0.24f), 5, true),
                    if (unicorn) poly("horn", "head", ColorRole.ACCENT, AnimationDrawingPoint(0.87f, 0.15f), false, 0.83f, 0.18f, 0.90f, 0.01f, 0.88f, 0.19f, 0.83f, 0.18f) else null,
                    AnimationDrawingPartPlan("eye", "head", listOf(AnimationDrawingPoint(0.82f, 0.22f), AnimationDrawingPoint(0.82f, 0.24f)), false, ColorRole.OUTLINE, null, null, 6, false),
                )
                val parts = listOfNotNull(
                    AnimationDrawingPartPlan("tail", "tail", listOf(AnimationDrawingPoint(0.20f, 0.48f), AnimationDrawingPoint(0.10f, 0.62f), AnimationDrawingPoint(0.08f, 0.78f)), false, ColorRole.HAIR, null, null, 0, true),
                    wings?.first,
                    AnimationDrawingPartPlan("back_leg", "back_leg", capsule(0.24f, 0.58f, 0.33f, 0.95f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.285f, 0.76f), 1, false),
                    AnimationDrawingPartPlan("front_leg", "front_leg", capsule(0.60f, 0.58f, 0.69f, 0.95f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.645f, 0.76f), 2, false),
                    AnimationDrawingPartPlan("body", "root", ellipsePoints(0.46f, 0.52f, 0.28f, 0.14f, 18), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.46f, 0.52f), 3, true),
                    wings?.second,
                ) + head
                ConstructedSubjectGeometry(
                    subject.width, subject.height, joints, parts.mapIndexed { i, p -> p.copy(depthOrder = i) }, "horse", 0.95f,
                    listOf("front_leg", "back_leg", "tail") + (if (winged) listOf("wings") else emptyList()) + (if (centaur) listOf("head", "jaw") else emptyList()),
                )
            }
            else -> {
                // Cat / dog / fox stylized quadruped (floppy ears + snout for dog, pointed ears for cat/fox).
                val isDog = Regex("""\b(dog|puppy|hound)\b""").containsMatchIn(desc)
                // Four legs, each a two-bone chain (hip/shoulder -> knee/hock). Near legs keep legacy IDs.
                val joints = mutableListOf(
                    AnimationDrawingJointPlan("root", null, 0.50f, 0.60f),
                    AnimationDrawingJointPlan("head", "root", 0.72f, 0.44f),
                    // Ears sway after the head moves: a dog's flop ear hangs from its top, pointed ears stand on their base.
                    if (isDog) AnimationDrawingJointPlan("flop_ear", "head", 0.68f, 0.31f) else AnimationDrawingJointPlan("ears", "head", 0.77f, 0.30f),
                    AnimationDrawingJointPlan("tail", "root", 0.22f, 0.52f),
                    AnimationDrawingJointPlan("back_leg", "root", 0.31f, 0.68f),
                    AnimationDrawingJointPlan("back_lower", "back_leg", 0.31f, 0.80f),
                    AnimationDrawingJointPlan("front_leg", "root", 0.65f, 0.68f),
                    AnimationDrawingJointPlan("front_lower", "front_leg", 0.65f, 0.80f),
                    AnimationDrawingJointPlan("back_leg_far", "root", 0.35f, 0.68f),
                    AnimationDrawingJointPlan("back_lower_far", "back_leg_far", 0.35f, 0.80f),
                    AnimationDrawingJointPlan("front_leg_far", "root", 0.69f, 0.68f),
                    AnimationDrawingJointPlan("front_lower_far", "front_leg_far", 0.69f, 0.80f),
                )
                val parts = mutableListOf(
                    AnimationDrawingPartPlan("back_leg_far", "back_leg_far", capsule(0.305f, 0.64f, 0.395f, 0.815f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.35f, 0.72f), 0, false),
                    AnimationDrawingPartPlan("back_lower_far", "back_lower_far", capsule(0.31f, 0.79f, 0.39f, 0.95f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.35f, 0.87f), 1, false),
                    AnimationDrawingPartPlan("front_leg_far", "front_leg_far", capsule(0.645f, 0.64f, 0.735f, 0.815f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.69f, 0.72f), 2, false),
                    AnimationDrawingPartPlan("front_lower_far", "front_lower_far", capsule(0.65f, 0.79f, 0.73f, 0.95f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.69f, 0.87f), 3, false),
                    AnimationDrawingPartPlan("tail", "tail", listOf(AnimationDrawingPoint(0.22f, 0.54f), AnimationDrawingPoint(0.11f, 0.40f), AnimationDrawingPoint(0.08f, 0.28f)), false, ColorRole.OUTLINE, null, null, 4, true),
                    AnimationDrawingPartPlan("back_leg", "back_leg", capsule(0.26f, 0.64f, 0.36f, 0.815f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.31f, 0.72f), 5, false),
                    AnimationDrawingPartPlan("back_lower", "back_lower", capsule(0.265f, 0.79f, 0.355f, 0.95f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.31f, 0.87f), 6, false),
                    AnimationDrawingPartPlan("front_leg", "front_leg", capsule(0.60f, 0.64f, 0.70f, 0.815f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.65f, 0.72f), 7, false),
                    AnimationDrawingPartPlan("front_lower", "front_lower", capsule(0.605f, 0.79f, 0.695f, 0.95f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.65f, 0.87f), 8, false),
                    AnimationDrawingPartPlan("body", "root", ellipsePoints(0.48f, 0.58f, 0.28f, 0.16f, 18), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.48f, 0.58f), 9, true),
                )
                if (isDog) {
                    parts += AnimationDrawingPartPlan("head", "head", ellipsePoints(0.76f, 0.38f, 0.13f, 0.12f, 16), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.76f, 0.38f), 10, true)
                    parts += AnimationDrawingPartPlan("snout", "head", capsule(0.84f, 0.36f, 0.94f, 0.45f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.89f, 0.40f), 11, false)
                    parts += AnimationDrawingPartPlan("ear_flop", "flop_ear", ellipsePoints(0.68f, 0.41f, 0.055f, 0.11f, 12), true, ColorRole.OUTLINE, ColorRole.HAIR, AnimationDrawingPoint(0.68f, 0.41f), 12, true)
                } else {
                    parts += AnimationDrawingPartPlan("ear_back", "ears", listOf(AnimationDrawingPoint(0.68f, 0.30f), AnimationDrawingPoint(0.71f, 0.14f), AnimationDrawingPoint(0.77f, 0.28f), AnimationDrawingPoint(0.68f, 0.30f)), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.72f, 0.25f), 10, false)
                    parts += AnimationDrawingPartPlan("ear_front", "ears", listOf(AnimationDrawingPoint(0.76f, 0.29f), AnimationDrawingPoint(0.81f, 0.15f), AnimationDrawingPoint(0.85f, 0.30f), AnimationDrawingPoint(0.76f, 0.29f)), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.805f, 0.255f), 11, false)
                    parts += AnimationDrawingPartPlan("head", "head", ellipsePoints(0.77f, 0.38f, 0.13f, 0.13f, 16), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.77f, 0.38f), 12, true)
                }
                if (Regex("""\bdragons?\b""").containsMatchIn(desc)) {
                    // Dragon: the quadruped rig plus two bat wings on the back and a spiked tail tip; pointed ears read as horns.
                    joints += AnimationDrawingJointPlan("wings", "root", 0.45f, 0.50f)
                    parts.add(0, AnimationDrawingPartPlan("wing_far", "wings", listOf(
                        AnimationDrawingPoint(0.40f, 0.50f), AnimationDrawingPoint(0.30f, 0.12f), AnimationDrawingPoint(0.40f, 0.20f),
                        AnimationDrawingPoint(0.48f, 0.14f), AnimationDrawingPoint(0.52f, 0.30f), AnimationDrawingPoint(0.56f, 0.48f), AnimationDrawingPoint(0.40f, 0.50f),
                    ), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.45f, 0.36f), 0, false))
                    parts += AnimationDrawingPartPlan("wing", "wings", listOf(
                        AnimationDrawingPoint(0.36f, 0.52f), AnimationDrawingPoint(0.18f, 0.06f), AnimationDrawingPoint(0.32f, 0.16f),
                        AnimationDrawingPoint(0.42f, 0.06f), AnimationDrawingPoint(0.48f, 0.26f), AnimationDrawingPoint(0.54f, 0.50f), AnimationDrawingPoint(0.36f, 0.52f),
                    ), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(0.40f, 0.34f), 13, false)
                    parts += AnimationDrawingPartPlan("tail_spike", "tail", listOf(
                        AnimationDrawingPoint(0.05f, 0.30f), AnimationDrawingPoint(0.08f, 0.20f), AnimationDrawingPoint(0.12f, 0.29f), AnimationDrawingPoint(0.05f, 0.30f),
                    ), true, ColorRole.OUTLINE, ColorRole.ACCENT, AnimationDrawingPoint(0.083f, 0.27f), 13, false)
                }
                val griffin = Regex("""\b(griffins?|gryphons?|griffons?|hippogriffs?)\b""").containsMatchIn(desc)
                if (griffin) {
                    // Griffin: lion body, white eagle head with a hooked golden beak, feathered wings.
                    joints += AnimationDrawingJointPlan("wings", "root", 0.45f, 0.44f)
                    val (far, near) = featherWings(0.45f, 0.44f, ColorRole.HIGHLIGHT, ColorRole.CLOUD)
                    parts.add(0, far)
                    parts += near
                    parts.replaceAll { if (it.id == "head") it.copy(fillRole = ColorRole.CLOUD) else it }
                    parts += poly("beak", "head", ColorRole.ACCENT, AnimationDrawingPoint(0.92f, 0.41f), false, 0.87f, 0.36f, 0.99f, 0.40f, 0.95f, 0.46f, 0.87f, 0.45f, 0.87f, 0.36f)
                }
                if (Regex("""\bsphinx(es)?\b""").containsMatchIn(desc)) {
                    // Sphinx: lion body with a person's face under a gold royal headdress with a blue band.
                    parts.removeAll { it.jointId == "ears" }
                    parts.replaceAll { if (it.id == "head") it.copy(fillRole = ColorRole.SKIN) else it }
                    val h = parts.indexOfFirst { it.id == "head" }
                    parts.add(h, poly("headdress", "head", ColorRole.ACCENT, AnimationDrawingPoint(0.76f, 0.30f), true, 0.64f, 0.56f, 0.64f, 0.34f, 0.70f, 0.24f, 0.80f, 0.22f, 0.88f, 0.27f, 0.90f, 0.34f, 0.86f, 0.46f, 0.80f, 0.50f, 0.70f, 0.52f, 0.64f, 0.56f))
                    parts.add(h + 2, poly("headdress_band", "head", ColorRole.WATER, AnimationDrawingPoint(0.77f, 0.305f), false, 0.67f, 0.29f, 0.87f, 0.29f, 0.875f, 0.32f, 0.665f, 0.32f, 0.67f, 0.29f))
                }
                if (Regex("""\b(cerberus|three[\s-]headed)\b""").containsMatchIn(desc)) {
                    // Cerberus: two more dog heads, one above and behind the first, one low in front (all turn with the head).
                    fun dogHead(id: String, cx: Float, cy: Float) = listOf(
                        AnimationDrawingPartPlan(id, "head", ellipsePoints(cx, cy, 0.11f, 0.10f, 14), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(cx, cy), 0, true),
                        AnimationDrawingPartPlan("${id}_snout", "head", capsule(cx + 0.06f, cy - 0.02f, cx + 0.15f, cy + 0.06f), true, ColorRole.OUTLINE, col, AnimationDrawingPoint(cx + 0.105f, cy + 0.02f), 0, false),
                        dot("${id}_eye", cx + 0.04f, cy - 0.03f, 0.012f, ColorRole.OUTLINE, 0).copy(jointId = "head"),
                        dot("${id}_nose", cx + 0.15f, cy, 0.012f, ColorRole.OUTLINE, 0).copy(jointId = "head"),
                    )
                    parts.addAll(parts.indexOfFirst { it.id == "head" }, dogHead("head_back", 0.60f, 0.22f))
                    parts += dogHead("head_low", 0.72f, 0.50f)
                }
                parts += AnimationDrawingPartPlan("eye", "head", listOf(AnimationDrawingPoint(0.81f, 0.35f), AnimationDrawingPoint(0.81f, 0.37f)), false, ColorRole.OUTLINE, null, null, 13, false)
                if (!griffin) parts += AnimationDrawingPartPlan("nose", "head", listOf(AnimationDrawingPoint(if (isDog) 0.92f else 0.89f, 0.39f), AnimationDrawingPoint(if (isDog) 0.94f else 0.91f, 0.39f)), false, ColorRole.OUTLINE, null, null, 14, false)
                ConstructedSubjectGeometry(
                    subject.width, subject.height, joints, parts.mapIndexed { i, part -> part.copy(depthOrder = i) }, if (isDog) "dog" else "animal", 0.95f,
                    listOf(
                        "front_leg", "back_leg", "tail", "head",
                        "front_lower", "back_lower", "front_leg_far", "back_leg_far", "front_lower_far", "back_lower_far",
                    ) + if (joints.any { it.id == "wings" }) listOf("wings") else emptyList(),
                )
            }
        }
    }

    private fun buildTree(subject: AnimationSceneCardSubject): ConstructedSubjectGeometry {
        val joints = listOf(
            AnimationDrawingJointPlan("root", null, 0.50f, 0.94f),
            AnimationDrawingJointPlan("canopy", "root", 0.50f, 0.50f),
            // Upper crown pivots on the lower canopy so wind sway carries follow-through.
            AnimationDrawingJointPlan("canopy_top", "canopy", 0.50f, 0.36f),
        )
        val descriptor = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
        val isPine = Regex("""\b(pine|evergreen|fir|spruce|conifer)\b""").containsMatchIn(descriptor)
        val canopyColor = if (subject.color == ColorRole.WOOD) ColorRole.FOLIAGE else subject.color
        val canopyParts = if (isPine) {
            listOf(
                AnimationDrawingPartPlan("canopy_lower", "canopy", listOf(AnimationDrawingPoint(0.50f, 0.24f), AnimationDrawingPoint(0.90f, 0.66f), AnimationDrawingPoint(0.10f, 0.66f), AnimationDrawingPoint(0.50f, 0.24f)), true, ColorRole.OUTLINE, canopyColor, AnimationDrawingPoint(0.50f, 0.54f), 1, false),
                AnimationDrawingPartPlan("canopy_upper", "canopy_top", listOf(AnimationDrawingPoint(0.50f, 0.06f), AnimationDrawingPoint(0.78f, 0.42f), AnimationDrawingPoint(0.22f, 0.42f), AnimationDrawingPoint(0.50f, 0.06f)), true, ColorRole.OUTLINE, canopyColor, AnimationDrawingPoint(0.50f, 0.30f), 2, false),
            )
        } else {
            listOf(
                AnimationDrawingPartPlan("canopy_left", "canopy", ellipsePoints(0.32f, 0.38f, 0.22f, 0.20f, 16), true, ColorRole.OUTLINE, canopyColor, AnimationDrawingPoint(0.32f, 0.38f), 1, true),
                AnimationDrawingPartPlan("canopy_right", "canopy", ellipsePoints(0.68f, 0.38f, 0.22f, 0.20f, 16), true, ColorRole.OUTLINE, canopyColor, AnimationDrawingPoint(0.68f, 0.38f), 2, true),
                AnimationDrawingPartPlan("canopy_top", "canopy_top", ellipsePoints(0.50f, 0.28f, 0.27f, 0.23f, 18), true, ColorRole.OUTLINE, canopyColor, AnimationDrawingPoint(0.50f, 0.28f), 3, true),
            )
        }
        val trunk = AnimationDrawingPartPlan("trunk", "root", listOf(AnimationDrawingPoint(0.42f, 0.48f), AnimationDrawingPoint(0.58f, 0.48f), AnimationDrawingPoint(0.61f, 0.96f), AnimationDrawingPoint(0.39f, 0.96f)), true, ColorRole.OUTLINE, ColorRole.WOOD, AnimationDrawingPoint(0.50f, 0.74f), 0, false)
        return ConstructedSubjectGeometry(subject.width, subject.height, joints, listOf(trunk) + canopyParts, "tree", 0.96f, listOf("canopy", "canopy_top"))
    }

    private fun buildVehicle(subject: AnimationSceneCardSubject): ConstructedSubjectGeometry {
        val descriptor = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
        if (Regex("""\brocket\b""").containsMatchIn(descriptor)) {
            val parts = listOf(
                AnimationDrawingPartPlan("fin_left", "root", listOf(AnimationDrawingPoint(0.34f, 0.66f), AnimationDrawingPoint(0.14f, 0.88f), AnimationDrawingPoint(0.34f, 0.86f), AnimationDrawingPoint(0.34f, 0.66f)), true, ColorRole.OUTLINE, ColorRole.RED, AnimationDrawingPoint(0.27f, 0.80f), 0, false),
                AnimationDrawingPartPlan("fin_right", "root", listOf(AnimationDrawingPoint(0.66f, 0.66f), AnimationDrawingPoint(0.86f, 0.88f), AnimationDrawingPoint(0.66f, 0.86f), AnimationDrawingPoint(0.66f, 0.66f)), true, ColorRole.OUTLINE, ColorRole.RED, AnimationDrawingPoint(0.73f, 0.80f), 1, false),
                AnimationDrawingPartPlan("fuselage", "root", rectanglePoints(0.34f, 0.30f, 0.66f, 0.86f), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.68f), 2, false),
                AnimationDrawingPartPlan("nosecone", "root", listOf(AnimationDrawingPoint(0.50f, 0.06f), AnimationDrawingPoint(0.66f, 0.30f), AnimationDrawingPoint(0.34f, 0.30f), AnimationDrawingPoint(0.50f, 0.06f)), true, ColorRole.OUTLINE, ColorRole.RED, AnimationDrawingPoint(0.50f, 0.22f), 3, false),
                AnimationDrawingPartPlan("porthole", "root", ellipsePoints(0.50f, 0.48f, 0.09f, 0.09f, 14), true, ColorRole.OUTLINE, ColorRole.SKY_BG, AnimationDrawingPoint(0.50f, 0.48f), 4, true),
            )
            return ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), parts, "rocket", 0.88f)
        }
        vehicleByHint(descriptor, subject.color)?.let { (joints, parts, kind, secondary) ->
            return ConstructedSubjectGeometry(subject.width, subject.height, joints, parts.mapIndexed { i, p -> p.copy(depthOrder = i) }, kind, 0.95f, secondary)
        }
        val joints = listOf(
            AnimationDrawingJointPlan("root", null, 0.50f, 0.58f),
            AnimationDrawingJointPlan("rear_wheel", "root", 0.27f, 0.80f),
            AnimationDrawingJointPlan("front_wheel", "root", 0.73f, 0.80f),
        )
        val isTruck = Regex("""\b(truck|van|bus|lorry)\b""").containsMatchIn(descriptor)
        val cabinPoints = if (isTruck) {
            listOf(AnimationDrawingPoint(0.08f, 0.22f), AnimationDrawingPoint(0.84f, 0.22f), AnimationDrawingPoint(0.90f, 0.52f), AnimationDrawingPoint(0.08f, 0.52f))
        } else {
            listOf(AnimationDrawingPoint(0.24f, 0.24f), AnimationDrawingPoint(0.68f, 0.24f), AnimationDrawingPoint(0.79f, 0.50f), AnimationDrawingPoint(0.16f, 0.50f))
        }
        val windowPoints = if (isTruck) rectanglePoints(0.64f, 0.28f, 0.83f, 0.48f)
        else listOf(AnimationDrawingPoint(0.28f, 0.29f), AnimationDrawingPoint(0.65f, 0.29f), AnimationDrawingPoint(0.73f, 0.47f), AnimationDrawingPoint(0.22f, 0.47f))
        val parts = listOf(
            AnimationDrawingPartPlan("chassis", "root", rectanglePoints(0.06f, 0.49f, 0.94f, 0.80f), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.64f), 0, false),
            AnimationDrawingPartPlan("cabin", "root", cabinPoints, true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.46f, 0.37f), 1, false),
            AnimationDrawingPartPlan("window", "root", windowPoints, true, ColorRole.OUTLINE, ColorRole.SKY_BG, if (isTruck) AnimationDrawingPoint(0.73f, 0.38f) else AnimationDrawingPoint(0.48f, 0.38f), 2, false),
            AnimationDrawingPartPlan("rear_wheel", "rear_wheel", ellipsePoints(0.27f, 0.80f, 0.12f, 0.15f, 16), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.27f, 0.80f), 3, true),
            AnimationDrawingPartPlan("rear_spoke", "rear_wheel", listOf(AnimationDrawingPoint(0.27f, 0.69f), AnimationDrawingPoint(0.27f, 0.91f)), false, ColorRole.METAL, null, null, 4, false),
            AnimationDrawingPartPlan("front_wheel", "front_wheel", ellipsePoints(0.73f, 0.80f, 0.12f, 0.15f, 16), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.73f, 0.80f), 5, true),
            AnimationDrawingPartPlan("front_spoke", "front_wheel", listOf(AnimationDrawingPoint(0.73f, 0.69f), AnimationDrawingPoint(0.73f, 0.91f)), false, ColorRole.METAL, null, null, 6, false),
        )
        return ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "vehicle", 0.95f, listOf("rear_wheel", "front_wheel"))
    }

    private data class VehicleBody(val joints: List<AnimationDrawingJointPlan>, val parts: List<AnimationDrawingPartPlan>, val kind: String, val secondary: List<String>)

    private fun poly(id: String, joint: String, fill: ColorRole?, seed: AnimationDrawingPoint?, smooth: Boolean, vararg xy: Float): AnimationDrawingPartPlan =
        AnimationDrawingPartPlan(id, joint, xy.toList().chunked(2).map { (x, y) -> AnimationDrawingPoint(x, y) }.let { if (it.size < 4) it + it.first() else it }, true, ColorRole.OUTLINE, fill, seed, 0, smooth)

    /** Two curved horns on the head (minotaur, viking and Loki helmets). */
    private fun hornPair(role: ColorRole) = listOf(
        poly("left_horn", "head", role, AnimationDrawingPoint(0.33f, 0.06f), true, 0.41f, 0.12f, 0.31f, 0.09f, 0.25f, 0.02f, 0.27f, 0.00f, 0.34f, 0.05f, 0.42f, 0.07f, 0.41f, 0.12f),
        poly("right_horn", "head", role, AnimationDrawingPoint(0.67f, 0.06f), true, 0.59f, 0.12f, 0.69f, 0.09f, 0.75f, 0.02f, 0.73f, 0.00f, 0.66f, 0.05f, 0.58f, 0.07f, 0.59f, 0.12f),
    )

    /** Story words for things held in the hand, and the drawing each one gets (see [heldParts]). */
    private val heldKinds = listOf(
        "swords?|blades?|daggers?|sabers?|sabres?|knife|knives" to "sword", "axes?" to "axe", "spears?|lances?|javelins?" to "spear",
        "tridents?" to "trident", "scepters?|sceptres?|staffs?" to "staff", "wands?" to "wand", "hammers?|mallets?" to "hammer",
        "clubs?" to "club", "shields?" to "shield", "lyres?|harps?" to "lyre", "torch(?:es)?" to "torch", "thunderbolts?|lightning" to "lightning",
    )

    /**
     * A held thing on the forearm, so it swings with the arm: right hand at (0.69, 0.61), drawn under the hand
     * that grips it; a shield rides the left forearm. Torch flames and lightning flicker on a `flame` joint.
     */
    private fun heldParts(kind: String): List<AnimationDrawingPartPlan> {
        val j = "right_forearm"
        fun shaft(top: Float, bottom: Float = 0.92f) = poly("${kind}_shaft", j, ColorRole.WOOD, AnimationDrawingPoint(0.69f, (top + bottom) / 2f), false, 0.682f, top, 0.698f, top, 0.698f, bottom, 0.682f, bottom, 0.682f, top)
        return when (kind) {
            "sword" -> listOf(
                poly("sword_blade", j, ColorRole.METAL, AnimationDrawingPoint(0.69f, 0.42f), false, 0.676f, 0.57f, 0.69f, 0.22f, 0.704f, 0.57f, 0.676f, 0.57f),
                poly("sword_guard", j, ColorRole.ACCENT, AnimationDrawingPoint(0.69f, 0.58f), false, 0.64f, 0.57f, 0.74f, 0.57f, 0.74f, 0.59f, 0.64f, 0.59f, 0.64f, 0.57f),
            )
            "spear" -> listOf(shaft(0.12f), poly("spear_head", j, ColorRole.METAL, AnimationDrawingPoint(0.69f, 0.09f), false, 0.672f, 0.13f, 0.69f, 0.02f, 0.708f, 0.13f, 0.672f, 0.13f))
            "trident" -> listOf(shaft(0.15f), poly("trident_head", j, ColorRole.ACCENT, AnimationDrawingPoint(0.69f, 0.13f), false, 0.635f, 0.15f, 0.64f, 0.03f, 0.655f, 0.11f, 0.68f, 0.11f, 0.69f, 0.01f, 0.70f, 0.11f, 0.725f, 0.11f, 0.74f, 0.03f, 0.745f, 0.15f, 0.635f, 0.15f))
            "staff" -> listOf(shaft(0.16f), AnimationDrawingPartPlan("staff_orb", j, ellipsePoints(0.69f, 0.13f, 0.035f, 0.03f, 10), true, ColorRole.OUTLINE, ColorRole.ACCENT, AnimationDrawingPoint(0.69f, 0.13f), 0, true))
            "wand" -> listOf(poly("wand", j, ColorRole.WOOD, AnimationDrawingPoint(0.704f, 0.51f), false, 0.684f, 0.62f, 0.712f, 0.40f, 0.724f, 0.402f, 0.696f, 0.62f, 0.684f, 0.62f), dot("wand_tip", 0.718f, 0.395f, 0.014f, ColorRole.ACCENT, 0).copy(jointId = j))
            "hammer" -> listOf(shaft(0.40f, 0.66f), poly("hammer_head", j, ColorRole.METAL, AnimationDrawingPoint(0.69f, 0.36f), false, 0.62f, 0.30f, 0.76f, 0.30f, 0.76f, 0.42f, 0.62f, 0.42f, 0.62f, 0.30f))
            "axe" -> listOf(shaft(0.28f, 0.68f), poly("axe_blade", j, ColorRole.METAL, AnimationDrawingPoint(0.74f, 0.35f), false, 0.70f, 0.30f, 0.78f, 0.26f, 0.80f, 0.36f, 0.78f, 0.44f, 0.70f, 0.40f, 0.70f, 0.30f))
            "club" -> listOf(poly("club", j, ColorRole.WOOD, AnimationDrawingPoint(0.70f, 0.42f), true, 0.675f, 0.64f, 0.66f, 0.36f, 0.68f, 0.28f, 0.72f, 0.28f, 0.74f, 0.36f, 0.705f, 0.64f, 0.675f, 0.64f))
            "lightning" -> listOf(poly("lightning_bolt", "flame", ColorRole.ACCENT, AnimationDrawingPoint(0.69f, 0.30f), false, 0.70f, 0.20f, 0.64f, 0.40f, 0.69f, 0.40f, 0.65f, 0.56f, 0.75f, 0.36f, 0.70f, 0.36f, 0.74f, 0.20f, 0.70f, 0.20f))
            "torch" -> listOf(
                shaft(0.44f, 0.66f),
                poly("torch_flame", "flame", ColorRole.RED, AnimationDrawingPoint(0.69f, 0.38f), true, 0.66f, 0.44f, 0.665f, 0.36f, 0.69f, 0.26f, 0.715f, 0.36f, 0.72f, 0.44f, 0.66f, 0.44f),
                poly("torch_core", "flame", ColorRole.ACCENT, AnimationDrawingPoint(0.69f, 0.40f), true, 0.675f, 0.44f, 0.68f, 0.39f, 0.69f, 0.34f, 0.70f, 0.39f, 0.705f, 0.44f, 0.675f, 0.44f),
            )
            "bow" -> listOf(line("bow", j, ColorRole.WOOD, 0.70f, 0.38f, 0.76f, 0.46f, 0.78f, 0.61f, 0.76f, 0.76f, 0.70f, 0.84f), line("bow_string", j, ColorRole.CLOUD, 0.70f, 0.38f, 0.70f, 0.84f))
            "lyre" -> listOf(
                poly("lyre", j, ColorRole.ACCENT, AnimationDrawingPoint(0.69f, 0.60f), false, 0.64f, 0.44f, 0.66f, 0.62f, 0.72f, 0.62f, 0.74f, 0.44f, 0.725f, 0.44f, 0.705f, 0.58f, 0.675f, 0.58f, 0.655f, 0.44f, 0.64f, 0.44f),
                line("lyre_strings", j, ColorRole.CLOUD, 0.68f, 0.47f, 0.68f, 0.58f),
            )
            "shield" -> listOf(
                AnimationDrawingPartPlan("shield", "left_forearm", ellipsePoints(0.31f, 0.56f, 0.11f, 0.085f, 18), true, ColorRole.OUTLINE, ColorRole.ACCENT, AnimationDrawingPoint(0.31f, 0.56f), 0, true),
                dot("shield_boss", 0.31f, 0.56f, 0.025f, ColorRole.METAL, 0).copy(jointId = "left_forearm"),
            )
            else -> emptyList()
        }
    }

    /** Feathered wings (pegasus, griffin) on a `wings` joint at ([jx], [jy]): a darker far wing, then the near wing. */
    private fun featherWings(jx: Float, jy: Float, far: ColorRole, near: ColorRole): Pair<AnimationDrawingPartPlan, AnimationDrawingPartPlan> {
        fun at(vararg xy: Float) = FloatArray(xy.size) { i -> xy[i] + if (i % 2 == 0) jx - 0.44f else jy - 0.40f }
        return poly("wing_far", "wings", far, AnimationDrawingPoint(jx + 0.02f, jy - 0.14f), true, *at(0.42f, 0.42f, 0.34f, 0.10f, 0.40f, 0.13f, 0.45f, 0.06f, 0.50f, 0.14f, 0.55f, 0.10f, 0.57f, 0.24f, 0.54f, 0.40f, 0.42f, 0.42f)) to
            poly("wing", "wings", near, AnimationDrawingPoint(jx - 0.04f, jy - 0.14f), true, *at(0.38f, 0.44f, 0.20f, 0.04f, 0.28f, 0.08f, 0.32f, 0.00f, 0.40f, 0.07f, 0.46f, 0.02f, 0.50f, 0.18f, 0.52f, 0.42f, 0.38f, 0.44f))
    }

    private fun line(id: String, joint: String, role: ColorRole, vararg xy: Float): AnimationDrawingPartPlan =
        AnimationDrawingPartPlan(id, joint, xy.toList().chunked(2).map { (x, y) -> AnimationDrawingPoint(x, y) }, false, role, null, null, 0, false)

    private fun wheel(id: String, joint: String, cx: Float, cy: Float, r: Float) = listOf(
        AnimationDrawingPartPlan(id, joint, ellipsePoints(cx, cy, r, r * 1.5f, 16), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(cx, cy), 0, true),
        line("${id}_spoke", joint, ColorRole.METAL, cx, cy - r * 1.5f, cx, cy + r * 1.5f),
    )

    /** Boats, ships, trains, bicycles, motorcycles, aeroplanes and helicopters, chosen by the story word's hint. */
    private fun vehicleByHint(d: String, color: ColorRole): VehicleBody? {
        fun has(w: String) = Regex("""\b($w)\b""").containsMatchIn(d)
        val root = AnimationDrawingJointPlan("root", null, 0.50f, 0.58f)
        val wheels = listOf(AnimationDrawingJointPlan("rear_wheel", "root", 0.27f, 0.80f), AnimationDrawingJointPlan("front_wheel", "root", 0.73f, 0.80f))
        return when {
            has("boat|ship|sailboat|canoe|yacht|ferry") -> {
                val big = has("ship|ferry")
                VehicleBody(listOf(root), listOf(
                    poly("hull", "root", ColorRole.WOOD, AnimationDrawingPoint(0.5f, 0.78f), false, 0.04f, 0.66f, 0.96f, 0.66f, 0.80f, 0.92f, 0.20f, 0.92f),
                    line("mast", "root", ColorRole.OUTLINE, 0.50f, 0.66f, 0.50f, 0.06f),
                    if (big) poly("funnel", "root", ColorRole.RED, AnimationDrawingPoint(0.5f, 0.45f), false, 0.38f, 0.36f, 0.62f, 0.36f, 0.62f, 0.66f, 0.38f, 0.66f)
                    else poly("sail", "root", ColorRole.CLOUD, AnimationDrawingPoint(0.62f, 0.38f), false, 0.52f, 0.10f, 0.52f, 0.62f, 0.90f, 0.62f),
                    poly("cabin", "root", color, AnimationDrawingPoint(0.30f, 0.56f), false, 0.18f, 0.48f, 0.38f, 0.48f, 0.38f, 0.66f, 0.18f, 0.66f),
                ), if (big) "ship" else "boat", emptyList())
            }
            has("train|locomotive") -> VehicleBody(listOf(root) + wheels, listOf(
                poly("carriage", "root", ColorRole.WOOD, AnimationDrawingPoint(0.22f, 0.50f), false, 0.02f, 0.30f, 0.38f, 0.30f, 0.38f, 0.78f, 0.02f, 0.78f),
                poly("boiler", "root", color, AnimationDrawingPoint(0.66f, 0.56f), true, 0.42f, 0.38f, 0.92f, 0.38f, 0.94f, 0.76f, 0.42f, 0.76f),
                poly("cab", "root", color, AnimationDrawingPoint(0.50f, 0.30f), false, 0.42f, 0.14f, 0.58f, 0.14f, 0.58f, 0.38f, 0.42f, 0.38f),
                poly("chimney", "root", ColorRole.SHADOW, AnimationDrawingPoint(0.82f, 0.28f), false, 0.76f, 0.16f, 0.88f, 0.16f, 0.86f, 0.38f, 0.78f, 0.38f),
                poly("window", "root", ColorRole.SKY_BG, AnimationDrawingPoint(0.50f, 0.25f), false, 0.45f, 0.18f, 0.55f, 0.18f, 0.55f, 0.30f, 0.45f, 0.30f),
            ) + wheel("rear_wheel", "rear_wheel", 0.27f, 0.80f, 0.08f) + wheel("front_wheel", "front_wheel", 0.73f, 0.80f, 0.08f), "train", listOf("rear_wheel", "front_wheel"))
            has("bicycle|bike|motorcycle|scooter|motorbike") -> VehicleBody(listOf(root) + wheels.map { it.copy(bindY = 0.76f) }, listOf(
                line("frame", "root", ColorRole.OUTLINE, 0.27f, 0.76f, 0.46f, 0.40f, 0.70f, 0.40f, 0.73f, 0.76f),
                line("fork", "root", ColorRole.OUTLINE, 0.70f, 0.40f, 0.62f, 0.22f),
                line("seat_post", "root", ColorRole.OUTLINE, 0.46f, 0.40f, 0.34f, 0.30f),
                poly("seat", "root", color, AnimationDrawingPoint(0.34f, 0.29f), false, 0.28f, 0.28f, 0.42f, 0.28f, 0.40f, 0.32f, 0.30f, 0.32f),
            ) + wheel("rear_wheel", "rear_wheel", 0.27f, 0.76f, 0.13f) + wheel("front_wheel", "front_wheel", 0.73f, 0.76f, 0.13f), "bicycle", listOf("rear_wheel", "front_wheel"))
            has("airplane|aeroplane|plane|jet|aircraft") -> VehicleBody(listOf(root), listOf(
                poly("tail_fin", "root", ColorRole.RED, AnimationDrawingPoint(0.16f, 0.30f), false, 0.06f, 0.18f, 0.22f, 0.44f, 0.08f, 0.50f),
                poly("fuselage", "root", color, AnimationDrawingPoint(0.5f, 0.52f), true, 0.04f, 0.50f, 0.20f, 0.40f, 0.82f, 0.40f, 0.96f, 0.50f, 0.82f, 0.62f, 0.20f, 0.62f),
                poly("wing", "root", ColorRole.STONE, AnimationDrawingPoint(0.50f, 0.58f), false, 0.38f, 0.52f, 0.62f, 0.52f, 0.46f, 0.86f, 0.34f, 0.86f),
                poly("cockpit", "root", ColorRole.SKY_BG, AnimationDrawingPoint(0.82f, 0.46f), true, 0.74f, 0.42f, 0.90f, 0.43f, 0.92f, 0.50f, 0.74f, 0.50f),
            ), "airplane", emptyList())
            has("helicopter|chopper") -> VehicleBody(listOf(root, AnimationDrawingJointPlan("rotor", "root", 0.50f, 0.20f)), listOf(
                poly("tail_boom", "root", color, AnimationDrawingPoint(0.14f, 0.52f), false, 0.02f, 0.46f, 0.34f, 0.50f, 0.34f, 0.58f, 0.02f, 0.54f),
                poly("cabin", "root", color, AnimationDrawingPoint(0.56f, 0.56f), true, 0.30f, 0.50f, 0.50f, 0.34f, 0.80f, 0.40f, 0.90f, 0.62f, 0.76f, 0.78f, 0.32f, 0.78f),
                poly("window", "root", ColorRole.SKY_BG, AnimationDrawingPoint(0.70f, 0.52f), true, 0.62f, 0.42f, 0.80f, 0.45f, 0.84f, 0.58f, 0.62f, 0.58f),
                line("mast", "root", ColorRole.OUTLINE, 0.50f, 0.34f, 0.50f, 0.20f),
                line("rotor_blades", "rotor", ColorRole.OUTLINE, 0.06f, 0.20f, 0.94f, 0.20f),
                line("skid", "root", ColorRole.OUTLINE, 0.34f, 0.88f, 0.84f, 0.88f),
                line("skid_leg", "root", ColorRole.OUTLINE, 0.46f, 0.78f, 0.46f, 0.88f),
            ), "helicopter", listOf("rotor"))
            else -> null
        }
    }

    private fun buildFurniture(subject: AnimationSceneCardSubject): ConstructedSubjectGeometry {
        val descriptor = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
        val isSofa = Regex("""\b(sofa|couch|loveseat)\b""").containsMatchIn(descriptor)
        val isChair = Regex("""\b(chair|stool|seat)\b""").containsMatchIn(descriptor)
        val isBench = Regex("""\bbench\b""").containsMatchIn(descriptor)
        val fill = subject.color
        val parts = if (isBench) {
            // Park bench: two back planks on posts, a long seat, two legs.
            listOf(
                AnimationDrawingPartPlan("back_post_left", "root", rectanglePoints(0.10f, 0.14f, 0.16f, 0.60f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.13f, 0.37f), 0, false),
                AnimationDrawingPartPlan("back_post_right", "root", rectanglePoints(0.84f, 0.14f, 0.90f, 0.60f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.87f, 0.37f), 1, false),
                AnimationDrawingPartPlan("back_plank_top", "root", rectanglePoints(0.06f, 0.16f, 0.94f, 0.26f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.50f, 0.21f), 2, false),
                AnimationDrawingPartPlan("back_plank_low", "root", rectanglePoints(0.06f, 0.32f, 0.94f, 0.42f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.50f, 0.37f), 3, false),
                AnimationDrawingPartPlan("seat", "root", rectanglePoints(0.04f, 0.52f, 0.96f, 0.62f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.50f, 0.57f), 4, false),
                AnimationDrawingPartPlan("leg_left", "root", rectanglePoints(0.10f, 0.62f, 0.17f, 0.95f), true, ColorRole.OUTLINE, ColorRole.METAL, AnimationDrawingPoint(0.135f, 0.78f), 5, false),
                AnimationDrawingPartPlan("leg_right", "root", rectanglePoints(0.83f, 0.62f, 0.90f, 0.95f), true, ColorRole.OUTLINE, ColorRole.METAL, AnimationDrawingPoint(0.865f, 0.78f), 6, false),
            )
        } else if (isSofa) {
            listOf(
                AnimationDrawingPartPlan("backrest", "root", rectanglePoints(0.10f, 0.24f, 0.90f, 0.62f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.50f, 0.42f), 0, false),
                AnimationDrawingPartPlan("seat_cushion", "root", rectanglePoints(0.12f, 0.56f, 0.88f, 0.82f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.50f, 0.69f), 1, false),
                AnimationDrawingPartPlan("arm_left", "root", rectanglePoints(0.05f, 0.42f, 0.16f, 0.84f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.105f, 0.63f), 2, false),
                AnimationDrawingPartPlan("arm_right", "root", rectanglePoints(0.84f, 0.42f, 0.95f, 0.84f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.895f, 0.63f), 3, false),
                AnimationDrawingPartPlan("leg_left", "root", rectanglePoints(0.10f, 0.84f, 0.18f, 0.95f), true, ColorRole.OUTLINE, ColorRole.WOOD, AnimationDrawingPoint(0.14f, 0.895f), 4, false),
                AnimationDrawingPartPlan("leg_right", "root", rectanglePoints(0.82f, 0.84f, 0.90f, 0.95f), true, ColorRole.OUTLINE, ColorRole.WOOD, AnimationDrawingPoint(0.86f, 0.895f), 5, false),
            )
        } else if (isChair) {
            listOf(
                AnimationDrawingPartPlan("backrest", "root", rectanglePoints(0.20f, 0.08f, 0.32f, 0.56f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.26f, 0.32f), 0, false),
                AnimationDrawingPartPlan("left_leg", "root", rectanglePoints(0.20f, 0.56f, 0.31f, 0.95f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.255f, 0.75f), 1, false),
                AnimationDrawingPartPlan("right_leg", "root", rectanglePoints(0.69f, 0.56f, 0.80f, 0.95f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.745f, 0.75f), 2, false),
                AnimationDrawingPartPlan("seat", "root", rectanglePoints(0.18f, 0.48f, 0.82f, 0.60f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.50f, 0.54f), 3, false),
            )
        } else {
            listOf(
                AnimationDrawingPartPlan("left_leg", "root", rectanglePoints(0.14f, 0.36f, 0.24f, 0.95f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.19f, 0.66f), 0, false),
                AnimationDrawingPartPlan("right_leg", "root", rectanglePoints(0.76f, 0.36f, 0.86f, 0.95f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.81f, 0.66f), 1, false),
                AnimationDrawingPartPlan("tabletop", "root", rectanglePoints(0.06f, 0.22f, 0.94f, 0.38f), true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(0.50f, 0.30f), 2, false),
            )
        }
        return ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), parts, "furniture", 0.95f)
    }

    // Matched on the subject's name only, so "a house near the bridge" stays a house.
    private val landmarkWords = Regex("""\b(castles?|palaces?|fortress(?:es)?|forts?|citadels?|temples?|museums?|parthenon|pyramids?|towers?|city|cities|skyscrapers?|bridges?)\b""")

    /** Castles, temples, pyramids, towers, city skylines and bridges each get their own silhouette instead of a house. */
    private fun buildLandmark(subject: AnimationSceneCardSubject): ConstructedSubjectGeometry {
        val name = subject.name.lowercase()
        val c = subject.color
        fun has(words: String) = Regex("""\b($words)\b""").containsMatchIn(name)
        fun pt(x: Float, y: Float) = AnimationDrawingPoint(x, y)
        fun rect(id: String, fill: ColorRole, l: Float, t: Float, r: Float, b: Float) = poly(id, "root", fill, pt((l + r) / 2f, (t + b) / 2f), false, l, t, r, t, r, b, l, b)
        val parts = mutableListOf<AnimationDrawingPartPlan>()
        when {
            has("castles?|palaces?|fortress(?:es)?|forts?|citadels?") -> {
                val roof = if (has("palaces?")) ColorRole.ACCENT else ColorRole.RED
                parts += rect("left_tower", c, 0.06f, 0.24f, 0.28f, 0.95f)
                parts += rect("right_tower", c, 0.72f, 0.24f, 0.94f, 0.95f)
                parts += rect("keep_wall", c, 0.26f, 0.42f, 0.74f, 0.95f)
                listOf(0.29f, 0.41f, 0.53f, 0.65f).forEachIndexed { i, x -> parts += rect("merlon_$i", c, x, 0.36f, x + 0.06f, 0.42f) }
                parts += poly("left_roof", "root", roof, pt(0.17f, 0.19f), false, 0.03f, 0.25f, 0.17f, 0.07f, 0.31f, 0.25f)
                parts += poly("right_roof", "root", roof, pt(0.83f, 0.19f), false, 0.69f, 0.25f, 0.83f, 0.07f, 0.97f, 0.25f)
                parts += line("flag_pole", "root", ColorRole.OUTLINE, 0.83f, 0.07f, 0.83f, 0.0f)
                parts += poly("flag", "root", ColorRole.RED, pt(0.86f, 0.025f), false, 0.83f, 0.0f, 0.92f, 0.025f, 0.83f, 0.05f)
                parts += rect("left_window", ColorRole.SHADOW, 0.15f, 0.42f, 0.19f, 0.52f)
                parts += rect("right_window", ColorRole.SHADOW, 0.81f, 0.42f, 0.85f, 0.52f)
                parts += poly("gate", "root", ColorRole.SHADOW, pt(0.50f, 0.84f), false, 0.42f, 0.95f, 0.42f, 0.74f, 0.45f, 0.68f, 0.50f, 0.66f, 0.55f, 0.68f, 0.58f, 0.74f, 0.58f, 0.95f)
            }
            has("temples?|museums?|parthenon") -> {
                // White marble unless the story gave a colour (STONE is the template default).
                val marble = if (c == ColorRole.STONE) ColorRole.CLOUD else c
                parts += rect("base_step", marble, 0.04f, 0.88f, 0.96f, 0.95f)
                parts += rect("upper_step", marble, 0.08f, 0.82f, 0.92f, 0.88f)
                parts += rect("cella", ColorRole.SHADOW, 0.14f, 0.40f, 0.86f, 0.82f)
                listOf(0.13f, 0.30f, 0.47f, 0.64f, 0.81f).forEachIndexed { i, x -> parts += rect("column_$i", marble, x, 0.40f, x + 0.06f, 0.82f) }
                parts += rect("beam", marble, 0.08f, 0.32f, 0.92f, 0.40f)
                parts += poly("pediment", "root", marble, pt(0.50f, 0.26f), false, 0.06f, 0.32f, 0.50f, 0.12f, 0.94f, 0.32f)
            }
            has("pyramids?") -> {
                // Sunlit sandstone face and a shaded face.
                val lit = if (c == ColorRole.STONE) ColorRole.HIGHLIGHT else c
                val shade = if (c == ColorRole.STONE) ColorRole.ACCENT else ColorRole.SHADOW
                val many = has("pyramids")
                if (many) {
                    parts += poly("small_pyramid_lit", "root", lit, pt(0.17f, 0.82f), false, 0.02f, 0.95f, 0.22f, 0.50f, 0.27f, 0.95f)
                    parts += poly("small_pyramid_shade", "root", shade, pt(0.30f, 0.84f), false, 0.22f, 0.50f, 0.42f, 0.95f, 0.27f, 0.95f)
                }
                val (l, apex, r) = if (many) Triple(0.30f, 0.64f, 0.98f) else Triple(0.04f, 0.50f, 0.96f)
                val split = apex + (r - apex) * 0.25f
                parts += poly("pyramid_lit", "root", lit, pt((l + apex + split) / 3f, 0.68f), false, l, 0.95f, apex, 0.12f, split, 0.95f)
                parts += poly("pyramid_shade", "root", shade, pt((apex + r + split) / 3f, 0.68f), false, apex, 0.12f, r, 0.95f, split, 0.95f)
            }
            has("towers?") -> {
                parts += rect("tower_body", c, 0.34f, 0.22f, 0.66f, 0.95f)
                parts += poly("tower_roof", "root", ColorRole.RED, pt(0.50f, 0.15f), false, 0.28f, 0.23f, 0.50f, 0.0f, 0.72f, 0.23f)
                parts += rect("tower_window", ColorRole.SHADOW, 0.46f, 0.36f, 0.54f, 0.48f)
                parts += poly("tower_door", "root", ColorRole.WOOD, pt(0.50f, 0.89f), false, 0.44f, 0.95f, 0.44f, 0.84f, 0.47f, 0.80f, 0.53f, 0.80f, 0.56f, 0.84f, 0.56f, 0.95f)
            }
            has("city|cities|skyscrapers?") -> {
                // Skyline of five blocks, each with two columns of lit windows.
                listOf(Triple(0.02f, 0.22f, 0.42f), Triple(0.20f, 0.42f, 0.12f), Triple(0.44f, 0.62f, 0.30f), Triple(0.62f, 0.84f, 0.04f), Triple(0.82f, 0.98f, 0.48f)).forEachIndexed { i, (l, r, top) ->
                    parts += rect("block_$i", if (i % 2 == 0) c else ColorRole.METAL, l, top, r, 0.95f)
                    var y = top + 0.06f
                    var k = 0
                    while (y < 0.84f && k < 6) {
                        parts += rect("window_${i}_$k", ColorRole.HIGHLIGHT, l + (r - l) * 0.2f, y, l + (r - l) * 0.4f, y + 0.04f)
                        parts += rect("window_${i}_${k + 1}", ColorRole.HIGHLIGHT, l + (r - l) * 0.6f, y, l + (r - l) * 0.8f, y + 0.04f)
                        y += 0.12f
                        k += 2
                    }
                }
            }
            else -> {
                // Bridge: a deck with an arch underneath and a railing on top.
                val arch = (0..8).map { k -> val t = k / 8f; pt(0.86f - 0.72f * t, 0.95f - 0.39f * sin(PI.toFloat() * t)) }
                parts += AnimationDrawingPartPlan("bridge_deck", "root", listOf(pt(0f, 0.40f), pt(1f, 0.40f), pt(1f, 0.95f)) + arch + pt(0f, 0.95f), true, ColorRole.OUTLINE, c, pt(0.06f, 0.70f), 0, false)
                parts += line("rail", "root", ColorRole.OUTLINE, 0.0f, 0.30f, 1.0f, 0.30f)
                listOf(0.08f, 0.30f, 0.50f, 0.70f, 0.92f).forEachIndexed { i, x -> parts += line("post_$i", "root", ColorRole.OUTLINE, x, 0.30f, x, 0.40f) }
            }
        }
        // "building" keeps the verifier's environment-object mapping for every landmark.
        return ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), parts.mapIndexed { i, p -> p.copy(depthOrder = i) }, "building", 0.95f)
    }

    private fun buildEnvironmentObject(subject: AnimationSceneCardSubject, stage: AnimationStage): ConstructedSubjectGeometry {
        val descriptor = "${subject.name} ${subject.description} ${subject.styleHint.orEmpty()}".lowercase()
        return when {
            Regex("""\bdoor\b""").containsMatchIn(descriptor) -> {
                val joints = listOf(
                    AnimationDrawingJointPlan("root", null, 0.50f, 0.50f),
                    AnimationDrawingJointPlan("door_panel", "root", 0.16f, 0.52f),
                )
                val parts = listOf(
                    AnimationDrawingPartPlan("doorway", "root", rectanglePoints(0.14f, 0.08f, 0.86f, 0.95f), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.50f, 0.52f), 0, false),
                    AnimationDrawingPartPlan("door_panel", "door_panel", rectanglePoints(0.16f, 0.10f, 0.84f, 0.95f), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.52f), 1, false),
                    AnimationDrawingPartPlan("knob", "door_panel", ellipsePoints(0.74f, 0.54f, 0.045f, 0.035f, 10), true, ColorRole.OUTLINE, ColorRole.ACCENT, AnimationDrawingPoint(0.74f, 0.54f), 2, true),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "door", 0.95f, listOf("door_panel"))
            }
            Regex("""\bwindow\b""").containsMatchIn(descriptor) -> {
                val parts = listOf(
                    AnimationDrawingPartPlan("frame", "root", rectanglePoints(0.10f, 0.10f, 0.90f, 0.90f), true, ColorRole.OUTLINE, ColorRole.SKY_BG, AnimationDrawingPoint(0.30f, 0.30f), 0, false),
                    AnimationDrawingPartPlan("mullion_v", "root", listOf(AnimationDrawingPoint(0.50f, 0.10f), AnimationDrawingPoint(0.50f, 0.90f)), false, ColorRole.OUTLINE, null, null, 1, false),
                    AnimationDrawingPartPlan("mullion_h", "root", listOf(AnimationDrawingPoint(0.10f, 0.50f), AnimationDrawingPoint(0.90f, 0.50f)), false, ColorRole.OUTLINE, null, null, 2, false),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), parts, "window", 0.90f)
            }
            Regex("""\bflower\b|\bplant\b""").containsMatchIn(descriptor) -> {
                val parts = listOf(
                    AnimationDrawingPartPlan("stem", "root", rectanglePoints(0.46f, 0.42f, 0.54f, 0.95f), true, ColorRole.OUTLINE, ColorRole.FOLIAGE, AnimationDrawingPoint(0.50f, 0.72f), 0, false),
                    AnimationDrawingPartPlan("leaf_l", "root", ellipsePoints(0.35f, 0.70f, 0.13f, 0.07f, 12), true, ColorRole.OUTLINE, ColorRole.FOLIAGE, AnimationDrawingPoint(0.35f, 0.70f), 1, true),
                    AnimationDrawingPartPlan("leaf_r", "root", ellipsePoints(0.65f, 0.66f, 0.13f, 0.07f, 12), true, ColorRole.OUTLINE, ColorRole.FOLIAGE, AnimationDrawingPoint(0.65f, 0.66f), 2, true),
                    AnimationDrawingPartPlan("petal_t", "root", ellipsePoints(0.50f, 0.20f, 0.12f, 0.12f, 12), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.20f), 3, true),
                    AnimationDrawingPartPlan("petal_b", "root", ellipsePoints(0.50f, 0.44f, 0.12f, 0.12f, 12), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.44f), 4, true),
                    AnimationDrawingPartPlan("petal_l", "root", ellipsePoints(0.36f, 0.32f, 0.12f, 0.12f, 12), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.36f, 0.32f), 5, true),
                    AnimationDrawingPartPlan("petal_r", "root", ellipsePoints(0.64f, 0.32f, 0.12f, 0.12f, 12), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.64f, 0.32f), 6, true),
                    AnimationDrawingPartPlan("center", "root", ellipsePoints(0.50f, 0.32f, 0.10f, 0.10f, 12), true, ColorRole.OUTLINE, ColorRole.ACCENT, AnimationDrawingPoint(0.50f, 0.32f), 7, true),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), parts, "flower", 0.95f)
            }
            "falling_leaves" !in descriptor && Regex("""\bleaf\b|\bleaves\b""").containsMatchIn(descriptor) -> {
                val parts = listOf(
                    AnimationDrawingPartPlan("blade", "root", ellipsePoints(0.50f, 0.50f, 0.38f, 0.22f, 14), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.50f), 0, true),
                    AnimationDrawingPartPlan("vein", "root", listOf(AnimationDrawingPoint(0.14f, 0.50f), AnimationDrawingPoint(0.86f, 0.50f)), false, ColorRole.OUTLINE, null, null, 1, false),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), parts, "leaf", 0.72f)
            }
            Regex("""\bcloud\b|\bclouds\b""").containsMatchIn(descriptor) -> ConstructedSubjectGeometry(
                subject.width, subject.height, rootOnly(),
                listOf(
                    AnimationDrawingPartPlan("puff_left", "root", ellipsePoints(0.30f, 0.58f, 0.22f, 0.24f, 14), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.30f, 0.58f), 0, true),
                    AnimationDrawingPartPlan("puff_right", "root", ellipsePoints(0.70f, 0.58f, 0.22f, 0.24f, 14), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.70f, 0.58f), 1, true),
                    AnimationDrawingPartPlan("puff_center", "root", ellipsePoints(0.50f, 0.44f, 0.28f, 0.30f, 16), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.44f), 2, true),
                ),
                "cloud", 0.82f,
            )
            Regex("""\b(sun|moon)\b""").containsMatchIn(descriptor) -> {
                val (w, h) = pixelEqualDimensions(subject.width, subject.height, stage)
                ConstructedSubjectGeometry(w, h, rootOnly(), listOf(AnimationDrawingPartPlan("disc", "root", ellipsePoints(0.50f, 0.50f, 0.42f, 0.42f, 24), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.50f), 0, true)), "celestial", 0.92f)
            }
            landmarkWords.containsMatchIn(subject.name.lowercase()) -> buildLandmark(subject)
            Regex("""\b(house|cabin|cottage|building|roof|rooftop)\b""").containsMatchIn(descriptor) -> ConstructedSubjectGeometry(
                subject.width, subject.height, rootOnly(),
                listOf(
                    AnimationDrawingPartPlan("walls", "root", rectanglePoints(0.14f, 0.42f, 0.86f, 0.95f), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.28f, 0.68f), 0, false),
                    AnimationDrawingPartPlan("roof", "root", listOf(AnimationDrawingPoint(0.50f, 0.08f), AnimationDrawingPoint(0.94f, 0.44f), AnimationDrawingPoint(0.06f, 0.44f), AnimationDrawingPoint(0.50f, 0.08f)), true, ColorRole.OUTLINE, ColorRole.WOOD, AnimationDrawingPoint(0.50f, 0.32f), 1, false),
                    AnimationDrawingPartPlan("door", "root", rectanglePoints(0.42f, 0.64f, 0.58f, 0.95f), true, ColorRole.OUTLINE, ColorRole.HAIR, AnimationDrawingPoint(0.50f, 0.80f), 2, false),
                    AnimationDrawingPartPlan("window", "root", rectanglePoints(0.64f, 0.54f, 0.79f, 0.70f), true, ColorRole.OUTLINE, ColorRole.SKY_BG, AnimationDrawingPoint(0.715f, 0.62f), 3, false),
                ),
                "house", 0.95f,
            )
            Regex("""\broad\b|\bhighway\b|\bstreet\b""").containsMatchIn(descriptor) -> ConstructedSubjectGeometry(
                subject.width, subject.height, rootOnly(),
                listOf(
                    AnimationDrawingPartPlan("asphalt", "root", rectanglePoints(0.0f, 0.12f, 1.0f, 0.96f), true, ColorRole.OUTLINE, ColorRole.STONE, AnimationDrawingPoint(0.50f, 0.54f), 0, false),
                    AnimationDrawingPartPlan("dash_1", "root", listOf(AnimationDrawingPoint(0.08f, 0.54f), AnimationDrawingPoint(0.24f, 0.54f)), false, ColorRole.HIGHLIGHT, null, null, 1, false),
                    AnimationDrawingPartPlan("dash_2", "root", listOf(AnimationDrawingPoint(0.42f, 0.54f), AnimationDrawingPoint(0.58f, 0.54f)), false, ColorRole.HIGHLIGHT, null, null, 2, false),
                    AnimationDrawingPartPlan("dash_3", "root", listOf(AnimationDrawingPoint(0.76f, 0.54f), AnimationDrawingPoint(0.92f, 0.54f)), false, ColorRole.HIGHLIGHT, null, null, 3, false),
                ),
                "road", 0.96f,
            )
            Regex("""\b(mountain|peak|hill)\b""").containsMatchIn(descriptor) -> ConstructedSubjectGeometry(
                subject.width, subject.height, rootOnly(),
                listOf(
                    AnimationDrawingPartPlan("slope", "root", listOf(AnimationDrawingPoint(0.05f, 0.95f), AnimationDrawingPoint(0.50f, 0.10f), AnimationDrawingPoint(0.95f, 0.95f), AnimationDrawingPoint(0.05f, 0.95f)), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.68f), 0, Regex("""\bhill\b""").containsMatchIn(descriptor)),
                ),
                "terrain", 0.95f,
            )
            Regex("""\b(snowfall|falling_leaves)\b""").containsMatchIn(descriptor) -> {
                // Snowflakes or autumn leaves scattered over the sky; the whole layer drifts down (fall_rain motion).
                val leaves = "falling_leaves" in descriptor
                val spots = listOf(
                    0.10f to 0.08f, 0.30f to 0.22f, 0.50f to 0.10f, 0.68f to 0.30f, 0.86f to 0.12f,
                    0.20f to 0.48f, 0.42f to 0.62f, 0.62f to 0.50f, 0.80f to 0.70f, 0.14f to 0.84f, 0.52f to 0.88f,
                )
                val bits = spots.mapIndexed { idx, (x, y) ->
                    val fill = if (leaves) (if (idx % 3 == 0) ColorRole.RED else if (idx % 3 == 1) ColorRole.ACCENT else ColorRole.FOLIAGE) else ColorRole.CLOUD
                    val pts = if (leaves) tiltedEllipse(x, y, 0.025f, 0.012f, idx * 37f, 10) else ellipsePoints(x, y, 0.012f, 0.012f, 8)
                    AnimationDrawingPartPlan(if (leaves) "leaf_$idx" else "flake_$idx", "root", pts, true, ColorRole.OUTLINE, fill, AnimationDrawingPoint(x, y), idx, true)
                }
                ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), bits, if (leaves) "leaves" else "snow", 0.95f)
            }
            Regex("""\b(rain|raindrop|raindrops|drizzle|downpour|shower)\b""").containsMatchIn(descriptor) -> {
                val dropColor = if (subject.color == ColorRole.OUTLINE) ColorRole.WATER else subject.color
                val drops = listOf(
                    0.12f to 0.10f, 0.28f to 0.24f, 0.44f to 0.12f, 0.60f to 0.28f,
                    0.76f to 0.14f, 0.88f to 0.32f, 0.18f to 0.56f, 0.36f to 0.66f,
                    0.54f to 0.52f, 0.72f to 0.64f, 0.84f to 0.72f, 0.24f to 0.82f,
                ).mapIndexed { idx, (dx, dy) ->
                    AnimationDrawingPartPlan(
                        id = "drop_$idx",
                        jointId = "root",
                        points = listOf(
                            AnimationDrawingPoint(dx, dy),
                            AnimationDrawingPoint((dx - 0.03f).coerceIn(0.01f, 0.99f), (dy + 0.12f).coerceIn(0.01f, 0.99f)),
                        ),
                        closed = false,
                        strokeRole = dropColor,
                        depthOrder = idx,
                        smooth = false,
                    )
                }
                ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), drops, "rain", 0.95f)
            }
            Regex("""\b(water|pond|lake|river|puddle|wave|waves)\b""").containsMatchIn(descriptor) -> {
                val waterColor = if (subject.color == ColorRole.OUTLINE) ColorRole.WATER else subject.color
                val parts = listOf(
                    AnimationDrawingPartPlan(
                        "water_body", "root",
                        listOf(
                            AnimationDrawingPoint(0.04f, 0.42f),
                            AnimationDrawingPoint(0.24f, 0.34f),
                            AnimationDrawingPoint(0.50f, 0.44f),
                            AnimationDrawingPoint(0.76f, 0.34f),
                            AnimationDrawingPoint(0.96f, 0.42f),
                            AnimationDrawingPoint(0.96f, 0.94f),
                            AnimationDrawingPoint(0.04f, 0.94f),
                            AnimationDrawingPoint(0.04f, 0.42f),
                        ),
                        true, ColorRole.OUTLINE, waterColor, AnimationDrawingPoint(0.50f, 0.70f), 0, true,
                    ),
                    AnimationDrawingPartPlan(
                        "ripple_1", "ripples",
                        listOf(AnimationDrawingPoint(0.18f, 0.62f), AnimationDrawingPoint(0.36f, 0.58f), AnimationDrawingPoint(0.52f, 0.62f)),
                        false, ColorRole.HIGHLIGHT, null, null, 1, true,
                    ),
                    AnimationDrawingPartPlan(
                        "ripple_2", "ripples",
                        listOf(AnimationDrawingPoint(0.54f, 0.76f), AnimationDrawingPoint(0.70f, 0.72f), AnimationDrawingPoint(0.84f, 0.76f)),
                        false, ColorRole.HIGHLIGHT, null, null, 2, true,
                    ),
                )
                // Ripples ride their own joint so the water surface drifts and shimmers (environmental motion).
                val joints = rootOnly() + AnimationDrawingJointPlan("ripples", "root", 0.50f, 0.68f)
                ConstructedSubjectGeometry(subject.width, subject.height, joints, parts, "water", 0.94f)
            }
            Regex("""\b(branch|bough|limb|twig|perch)\b""").containsMatchIn(descriptor) -> {
                val parts = listOf(
                    AnimationDrawingPartPlan(
                        "main_branch", "root",
                        listOf(
                            AnimationDrawingPoint(0.04f, 0.56f),
                            AnimationDrawingPoint(0.50f, 0.46f),
                            AnimationDrawingPoint(0.96f, 0.40f),
                            AnimationDrawingPoint(0.96f, 0.50f),
                            AnimationDrawingPoint(0.50f, 0.58f),
                            AnimationDrawingPoint(0.04f, 0.68f),
                            AnimationDrawingPoint(0.04f, 0.56f),
                        ),
                        true, ColorRole.OUTLINE, ColorRole.WOOD, AnimationDrawingPoint(0.50f, 0.52f), 0, false,
                    ),
                    AnimationDrawingPartPlan(
                        "leaf_tip", "root",
                        ellipsePoints(0.86f, 0.34f, 0.09f, 0.06f, 10),
                        true, ColorRole.OUTLINE, ColorRole.FOLIAGE, AnimationDrawingPoint(0.86f, 0.34f), 1, true,
                    ),
                )
                ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), parts, "branch", 0.68f)
            }
            Regex("""\b(spark|sparks|particle|particles|burst|dust|confetti)\b""").containsMatchIn(descriptor) -> {
                val rayCount = 8
                val rays = (0 until rayCount).map { idx ->
                    val angle = 2f * PI.toFloat() * idx / rayCount.toFloat()
                    AnimationDrawingPartPlan(
                        id = "ray_$idx",
                        jointId = "root",
                        points = listOf(
                            AnimationDrawingPoint((0.50f + 0.14f * cos(angle)).coerceIn(0f, 1f), (0.50f + 0.14f * sin(angle)).coerceIn(0f, 1f)),
                            AnimationDrawingPoint((0.50f + 0.44f * cos(angle)).coerceIn(0f, 1f), (0.50f + 0.44f * sin(angle)).coerceIn(0f, 1f)),
                        ),
                        closed = false,
                        strokeRole = subject.color,
                        depthOrder = idx,
                        smooth = false,
                    )
                }
                ConstructedSubjectGeometry(subject.width, subject.height, rootOnly(), rays, "particle", 0.94f)
            }
            Regex("""\b(rock|boulder|stone)\b""").containsMatchIn(descriptor) -> ConstructedSubjectGeometry(
                subject.width, subject.height, rootOnly(),
                listOf(
                    AnimationDrawingPartPlan(
                        "rock_body", "root",
                        listOf(
                            AnimationDrawingPoint(0.10f, 0.94f), AnimationDrawingPoint(0.16f, 0.50f),
                            AnimationDrawingPoint(0.38f, 0.24f), AnimationDrawingPoint(0.68f, 0.28f),
                            AnimationDrawingPoint(0.88f, 0.58f), AnimationDrawingPoint(0.92f, 0.94f),
                            AnimationDrawingPoint(0.10f, 0.94f),
                        ),
                        true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.66f), 0, false,
                    ),
                ),
                "rock", 0.94f,
            )
            else -> ConstructedSubjectGeometry(
                subject.width, subject.height, rootOnly(),
                listOf(AnimationDrawingPartPlan("prop_body", "root", rectanglePoints(0.08f, 0.12f, 0.92f, 0.95f), true, ColorRole.OUTLINE, subject.color, AnimationDrawingPoint(0.50f, 0.54f), 0, false)),
                "environment_object", 0.95f,
            )
        }
    }

    /** Compositional builder assembling novel concepts from reusable primitive [SubjectComponentSpec]s. */
    private fun buildComposite(subject: AnimationSceneCardSubject): ConstructedSubjectGeometry {
        val specs = subject.components
        require(specs.isNotEmpty()) {
            "Subject '${subject.id}' uses COMPOSITE shape but supplies no components."
        }
        val parts = specs.sortedBy { it.depthOrder }.mapIndexed { idx, comp ->
            val halfW = (comp.width * 0.5f).coerceIn(0.02f, 0.48f)
            val halfH = (comp.height * 0.5f).coerceIn(0.02f, 0.48f)
            val l = (comp.offsetX - halfW).coerceIn(0.02f, 0.96f)
            val r = (comp.offsetX + halfW).coerceIn(l + 0.02f, 0.98f)
            val t = (comp.offsetY - halfH).coerceIn(0.02f, 0.96f)
            val b = (comp.offsetY + halfH).coerceIn(t + 0.02f, 0.98f)
            val cx = (l + r) * 0.5f
            val cy = (t + b) * 0.5f
            val rx = (r - l) * 0.5f
            val ry = (b - t) * 0.5f
            val prim = comp.primitive.trim().uppercase().replace('-', '_')
            val (pts, isClosed, defaultSmooth) = when (prim) {
                "CIRCLE", "ELLIPSE", "OVAL" -> Triple(ellipsePoints(cx, cy, rx, ry, 18), true, true)
                "ROUNDED_RECTANGLE", "ROUNDED_RECT" -> Triple(roundedRectanglePoints(l, t, r, b, 0.20f, 3), true, false)
                "TRIANGLE" -> Triple(
                    listOf(AnimationDrawingPoint(cx, t), AnimationDrawingPoint(r, b), AnimationDrawingPoint(l, b), AnimationDrawingPoint(cx, t)),
                    true,
                    false,
                )
                "POLYGON" -> Triple(regularPolygonPoints(comp.sides, cx, cy, rx, ry), true, false)
                "LINE" -> Triple(listOf(AnimationDrawingPoint(l, cy), AnimationDrawingPoint(r, cy)), false, false)
                "ARC" -> Triple(arcPoints(cx, b, rx, ry * 1.6f, 180f, 180f, 10), false, true)
                else -> Triple(rectanglePoints(l, t, r, b), true, false)
            }
            val closed = comp.closed && isClosed
            val seed = if (closed && comp.filled) {
                if (prim == "TRIANGLE") AnimationDrawingPoint(cx, (t + b * 2f) / 3f)
                else AnimationDrawingPoint(cx, cy)
            } else null
            AnimationDrawingPartPlan(
                id = comp.id.ifBlank { "comp_$idx" },
                jointId = "root",
                points = pts,
                closed = closed,
                strokeRole = if (closed) comp.strokeRole else comp.color,
                fillRole = if (closed && comp.filled) comp.color else null,
                fillSeed = seed,
                depthOrder = comp.depthOrder,
                smooth = comp.smooth ?: defaultSmooth,
            )
        }
        val bottomY = parts.flatMap { it.points }.maxOfOrNull { it.y } ?: 0.95f
        return ConstructedSubjectGeometry(
            scaleX = subject.width,
            scaleY = subject.height,
            joints = rootOnly(),
            parts = parts,
            kind = "composite",
            bottomLocalY = bottomY,
        )
    }

    private fun rootOnly(): List<AnimationDrawingJointPlan> =
        listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f))

    private fun pixelEqualDimensions(width: Float, height: Float, stage: AnimationStage): Pair<Float, Float> {
        val diameterPx = min(width * stage.widthPx, height * stage.heightPx)
        val normW = (diameterPx / stage.widthPx.toFloat()).coerceIn(0.02f, 1.5f)
        val normH = (diameterPx / stage.heightPx.toFloat()).coerceIn(0.02f, 1.5f)
        return normW to normH
    }

    private fun starPoints(tips: Int, cx: Float, cy: Float, outerR: Float, innerR: Float): List<AnimationDrawingPoint> {
        val total = tips * 2
        val pts = (0 until total).map { index ->
            val r = if (index % 2 == 0) outerR else innerR
            val angle = -PI.toFloat() / 2f + 2f * PI.toFloat() * index / total.toFloat()
            AnimationDrawingPoint((cx + r * cos(angle)).coerceIn(0f, 1f), (cy + r * sin(angle)).coerceIn(0f, 1f))
        }
        return pts + pts.first()
    }

    /** Brow line (outer, middle, inner) for the feeling: angry = inner ends down, sad = inner ends up, scared/surprised = raised. */
    private fun browPoints(ex: Float, isLeft: Boolean, feeling: String): List<AnimationDrawingPoint> {
        val (outer, mid, inner) = when (feeling) {
            "angry" -> Triple(0.142f, 0.152f, 0.168f)
            "sad" -> Triple(0.165f, 0.153f, 0.138f)
            "scared", "surprised" -> Triple(0.138f, 0.126f, 0.138f)
            "happy" -> Triple(0.150f, 0.142f, 0.150f)
            else -> Triple(0.155f, 0.148f, 0.153f)
        }
        val o = if (isLeft) ex - 0.025f else ex + 0.025f
        val i = if (isLeft) ex + 0.025f else ex - 0.025f
        return listOf(AnimationDrawingPoint(o, outer), AnimationDrawingPoint(ex, mid), AnimationDrawingPoint(i, inner))
    }

    private fun buildHumanMouthPart(subject: AnimationSceneCardSubject): AnimationDrawingPartPlan {
        val expr = (subject.expression ?: "${subject.description} ${subject.styleHint.orEmpty()}").lowercase()
        return when {
            Regex("""\b(surprised|shocked|startled|gasp|amazed|scared)\b""").containsMatchIn(expr) ->
                AnimationDrawingPartPlan("mouth", "head", ellipsePoints(0.50f, 0.25f, 0.032f, 0.028f, 10), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.50f, 0.25f), 14, true)
            Regex("""\b(talking|speaking|chatting|shouting)\b""").containsMatchIn(expr) ->
                AnimationDrawingPartPlan("mouth", "head", ellipsePoints(0.50f, 0.25f, 0.042f, 0.020f, 10), true, ColorRole.OUTLINE, ColorRole.SHADOW, AnimationDrawingPoint(0.50f, 0.25f), 14, true)
            Regex("""\b(sad|frown|worried|angry)\b""").containsMatchIn(expr) ->
                AnimationDrawingPartPlan("mouth", "head", listOf(AnimationDrawingPoint(0.46f, 0.26f), AnimationDrawingPoint(0.50f, 0.242f), AnimationDrawingPoint(0.54f, 0.26f)), false, ColorRole.OUTLINE, null, null, 14, true)
            Regex("""\bhappy\b""").containsMatchIn(expr) ->
                AnimationDrawingPartPlan("mouth", "head", listOf(AnimationDrawingPoint(0.45f, 0.24f), AnimationDrawingPoint(0.50f, 0.272f), AnimationDrawingPoint(0.55f, 0.24f)), false, ColorRole.OUTLINE, null, null, 14, true)
            else ->
                AnimationDrawingPartPlan("mouth", "head", listOf(AnimationDrawingPoint(0.46f, 0.245f), AnimationDrawingPoint(0.50f, 0.26f), AnimationDrawingPoint(0.54f, 0.245f)), false, ColorRole.OUTLINE, null, null, 14, true)
        }
    }

    /** Returns a canonical closed local contour for shape-morph interpolation targets. */
    fun canonicalMorphContour(targetShape: AnimationSceneCardShape, samples: Int = 24): List<AnimationDrawingPoint> {
        val raw = when (targetShape) {
            AnimationSceneCardShape.CIRCLE, AnimationSceneCardShape.BALL -> ellipsePoints(0.5f, 0.5f, 0.45f, 0.45f, samples)
            AnimationSceneCardShape.ELLIPSE -> ellipsePoints(0.5f, 0.5f, 0.46f, 0.34f, samples)
            AnimationSceneCardShape.TRIANGLE -> listOf(
                AnimationDrawingPoint(0.50f, 0.05f),
                AnimationDrawingPoint(0.95f, 0.94f),
                AnimationDrawingPoint(0.05f, 0.94f),
                AnimationDrawingPoint(0.50f, 0.05f),
            )
            AnimationSceneCardShape.POLYGON -> starPoints(5, 0.5f, 0.5f, 0.45f, 0.22f)
            AnimationSceneCardShape.ROUNDED_RECTANGLE -> roundedRectanglePoints(0.06f, 0.08f, 0.94f, 0.92f, 0.24f, 4)
            else -> rectanglePoints(0.06f, 0.08f, 0.94f, 0.92f).let { it + it.first() }
        }
        return resampleClosedContour(raw, samples)
    }

    /** Resamples any closed polyline to [sampleCount] evenly arc-length-spaced vertices (plus closing point). */
    fun resampleClosedContour(input: List<AnimationDrawingPoint>, sampleCount: Int = 24): List<AnimationDrawingPoint> {
        val n = sampleCount.coerceIn(6, 48)
        if (input.size < 2) return input
        val closed = if (input.first() == input.last()) input else input + input.first()
        val segLens = FloatArray(closed.size - 1)
        var total = 0f
        for (i in segLens.indices) {
            val dx = closed[i + 1].x - closed[i].x
            val dy = closed[i + 1].y - closed[i].y
            val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
            segLens[i] = len
            total += len
        }
        if (total < 0.0001f) return List(n + 1) { closed.first() }
        val result = ArrayList<AnimationDrawingPoint>(n + 1)
        for (k in 0 until n) {
            val targetDist = (k.toFloat() / n.toFloat()) * total
            var acc = 0f
            var pt = closed.last()
            for (s in segLens.indices) {
                val l = segLens[s]
                if (acc + l >= targetDist || s == segLens.lastIndex) {
                    val lt = if (l <= 0.0001f) 0f else ((targetDist - acc) / l).coerceIn(0f, 1f)
                    pt = AnimationDrawingPoint(
                        (closed[s].x + (closed[s + 1].x - closed[s].x) * lt).coerceIn(0f, 1f),
                        (closed[s].y + (closed[s + 1].y - closed[s].y) * lt).coerceIn(0f, 1f),
                    )
                    break
                }
                acc += l
            }
            result += pt
        }
        result += result.first()
        return result
    }

    /** Linearly morphs two resampled closed contours by normalized blend factor [t] in `[0, 1]`. */
    fun morphContours(
        source: List<AnimationDrawingPoint>,
        target: List<AnimationDrawingPoint>,
        t: Float,
        samples: Int = 24,
    ): List<AnimationDrawingPoint> {
        val clampedT = t.coerceIn(0f, 1f)
        val a = resampleClosedContour(source, samples)
        val b = resampleClosedContour(target, samples)
        val count = min(a.size, b.size)
        val out = ArrayList<AnimationDrawingPoint>(count)
        for (i in 0 until count) {
            out += AnimationDrawingPoint(
                (a[i].x + (b[i].x - a[i].x) * clampedT).coerceIn(0f, 1f),
                (a[i].y + (b[i].y - a[i].y) * clampedT).coerceIn(0f, 1f),
            )
        }
        return out
    }

    private fun polygonCentroid(points: List<AnimationDrawingPoint>): AnimationDrawingPoint {
        val unique = if (points.size > 1 && points.first() == points.last()) points.dropLast(1) else points
        if (unique.isEmpty()) return AnimationDrawingPoint(0.5f, 0.5f)
        val avgX = unique.map { it.x }.average().toFloat().coerceIn(0.05f, 0.95f)
        val avgY = unique.map { it.y }.average().toFloat().coerceIn(0.05f, 0.95f)
        return AnimationDrawingPoint(max(0.05f, avgX), max(0.05f, avgY))
    }
}

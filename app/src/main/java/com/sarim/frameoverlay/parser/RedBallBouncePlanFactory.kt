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
import com.sarim.frameoverlay.model.AnimationStage
import com.sarim.frameoverlay.model.AnimationSubjectPlan
import com.sarim.frameoverlay.model.AnimationTransform2D
import com.sarim.frameoverlay.model.ColorRole
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * First deterministic scene-card implementation. It intentionally supports only an explicit
 * single red-ball / one-rebound / flat-ground brief; unsupported scripts return null.
 * No model, image service, premade character or network resource is used.
 */
object RedBallBouncePlanFactory {
    private val durationPattern = Regex("""\b(\d+(?:\.\d+)?)\s*(?:seconds?|secs?|s)\b""", RegexOption.IGNORE_CASE)

    fun supports(script: String): Boolean = isSupportedBrief(script)

    fun createIfSupported(
        script: String,
        fps: Int,
        stage: AnimationStage,
        defaultDurationSec: Float,
    ): AnimationProductionPlan? {
        if (!isSupportedBrief(script) || fps !in 1..60 || stage.widthPx <= 0 || stage.heightPx <= 0) return null
        val requestedDuration = durationPattern.find(script)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            ?: defaultDurationSec
        if (!requestedDuration.isFinite() || requestedDuration !in 0.5f..3.0f) return null
        val totalFrames = (fps * requestedDuration).roundToInt()
        if (totalFrames !in 8..180) return null

        val firstImpact = (totalFrames * 0.38f).roundToInt().coerceIn(1, totalFrames - 4)
        val impactRelease = (firstImpact + (totalFrames / 24).coerceAtLeast(1)).coerceAtMost(totalFrames - 3)
        val reboundApex = (totalFrames * 0.65f).roundToInt().coerceIn(impactRelease + 1, totalFrames - 2)
        val secondContact = (totalFrames * 0.88f).roundToInt().coerceIn(reboundApex + 1, totalFrames - 2)

        val floorTop = 0.784f
        val radiusY = 0.075f
        val stageAspectRatio = stage.widthPx.toFloat() / stage.heightPx.toFloat()
        if (stageAspectRatio !in 0.5f..2.0f) return null
        // Compensate for independently normalized axes so the rasterized ball stays circular.
        val radiusX = radiusY / stageAspectRatio
        val startCenterY = 0.18f
        val restCenterY = floorTop - radiusY
        val squashScaleY = 0.62f
        val squashScaleX = 1.24f
        val squashCenterY = floorTop - radiusY * squashScaleY
        val reboundStartCenterY = floorTop - radiusY * 1.08f
        val reboundApexCenterY = restCenterY - 0.24f

        val keyPoses = (0 until totalFrames).map { frame ->
            val pose = when {
                frame < firstImpact -> {
                    val t = frame.toFloat() / firstImpact
                    val eased = t * t
                    Pose(lerp(startCenterY, restCenterY, eased), 1f, 1f, "Accelerating vertical fall")
                }
                frame < impactRelease -> Pose(
                    squashCenterY, squashScaleX, squashScaleY, "First ground impact and squash",
                )
                frame < reboundApex -> {
                    val t = (frame - impactRelease).toFloat() / (reboundApex - impactRelease)
                    val eased = 1f - (1f - t) * (1f - t)
                    Pose(
                        lerp(reboundStartCenterY, reboundApexCenterY, eased),
                        lerp(0.94f, 1f, eased),
                        lerp(1.08f, 1f, eased),
                        "Single diminishing rebound rising",
                    )
                }
                frame < secondContact -> {
                    val t = (frame - reboundApex).toFloat() / (secondContact - reboundApex)
                    val eased = t * t
                    Pose(lerp(reboundApexCenterY, restCenterY, eased), 1f, 1f, "Ball descends after its single rebound")
                }
                frame == secondContact -> Pose(
                    floorTop - radiusY * 0.88f, 1.08f, 0.88f, "Final settling contact without another rebound",
                )
                else -> Pose(restCenterY, 1f, 1f, "Stable final resting pose")
            }
            AnimationKeyPosePlan(
                frameIndex = frame,
                description = pose.description,
                jointTransforms = mapOf(
                    "root" to AnimationTransform2D(
                        x = 0f,
                        y = pose.centerY - startCenterY,
                        scaleX = pose.scaleX,
                        scaleY = pose.scaleY,
                    ),
                ),
            )
        }

        val floor = AnimationSubjectPlan(
            id = "floor",
            name = "Grey floor",
            kind = "environment",
            species = "flat grey ground plane",
            visualIdentity = "A level grey floor spanning the full stage width; static throughout the scene.",
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
            drawingOrder = 0,
            layerRole = AnimationDrawingLayerRole.BACKGROUND,
            drawingBlueprint = AnimationDrawingBlueprint(
                anchorX = 0.5f,
                anchorY = 0.82f,
                scaleX = 1f,
                scaleY = 0.3f,
                joints = listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "floor_surface",
                        jointId = "root",
                        points = listOf(
                            AnimationDrawingPoint(0.05f, 0.38f),
                            AnimationDrawingPoint(0.95f, 0.38f),
                            AnimationDrawingPoint(0.95f, 0.62f),
                            AnimationDrawingPoint(0.05f, 0.62f),
                        ),
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = ColorRole.STONE,
                        fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                        depthOrder = 0,
                    ),
                ),
            ),
        )
        val ball = AnimationSubjectPlan(
            id = "red_ball",
            name = "Red ball",
            kind = "object",
            species = "round red rubber ball",
            visualIdentity = "A small round red rubber ball with a dark outline and a subtle curved highlight.",
            animationMethod = AnimationMethod.FRAME_BY_FRAME,
            drawingOrder = 1,
            layerRole = AnimationDrawingLayerRole.SUBJECT,
            continuityLocks = listOf("round silhouette", "red fill", "dark outline"),
            drawingBlueprint = AnimationDrawingBlueprint(
                anchorX = 0.5f,
                anchorY = startCenterY,
                scaleX = 1f,
                scaleY = 1f,
                joints = listOf(AnimationDrawingJointPlan("root", null, 0.5f, 0.5f)),
                parts = listOf(
                    AnimationDrawingPartPlan(
                        id = "ball_body",
                        jointId = "root",
                        points = (0 until 24).map { index ->
                            val angle = 2f * PI.toFloat() * index / 24f
                            AnimationDrawingPoint(0.5f + cos(angle) * radiusX, 0.5f + sin(angle) * radiusY)
                        },
                        closed = true,
                        strokeRole = ColorRole.OUTLINE,
                        fillRole = ColorRole.RED,
                        fillSeed = AnimationDrawingPoint(0.5f, 0.5f),
                        depthOrder = 0,
                    ),
                    AnimationDrawingPartPlan(
                        id = "ball_highlight",
                        jointId = "root",
                        points = listOf(
                            AnimationDrawingPoint(0.465f, 0.462f),
                            AnimationDrawingPoint(0.48f, 0.447f),
                            AnimationDrawingPoint(0.505f, 0.442f),
                        ),
                        closed = false,
                        strokeRole = ColorRole.HIGHLIGHT,
                        depthOrder = 1,
                    ),
                ),
            ),
        )
        val plan = AnimationProductionPlan(
            id = "red_ball_bounce",
            name = "Red Ball Bounce",
            fps = fps,
            stage = stage,
            totalFrames = totalFrames,
            scenes = listOf(
                AnimationScenePlan("scene_red_ball", "Red ball bounce", 0, totalFrames, listOf("floor", "red_ball")),
            ),
            subjects = listOf(floor, ball),
            actions = listOf(
                AnimationActionPlan(
                    id = "action_red_ball_bounce",
                    sceneId = "scene_red_ball",
                    subjectId = "red_ball",
                    startFrame = 0,
                    endFrameExclusive = totalFrames,
                    actionName = "fall_bounce_settle",
                    motionIntent = "Accelerating fall, first-contact squash, exactly one diminishing rebound, final landing and rest.",
                    method = AnimationMethod.FRAME_BY_FRAME,
                    keyPoses = keyPoses,
                ),
            ),
        )
        AnimationProductionPlanValidator.requireValid(plan)
        return plan
    }

    private fun isSupportedBrief(script: String): Boolean {
        val text = script.lowercase()
        val hasSingleBall = Regex("""\bball\b""").containsMatchIn(text) &&
            !Regex("""\bballs\b""").containsMatchIn(text) &&
            !Regex("""\b(?:two|three|several|multiple|both|many)\s+(?:red\s+)?balls?\b""").containsMatchIn(text)
        val hasRed = Regex("""\bred\b""").containsMatchIn(text)
        val hasFall = Regex("""\b(fall|falls|falling|drop|drops|dropping)\b""").containsMatchIn(text)
        val hasBounce = Regex("""\b(bounce|bounces|bouncing|rebound|rebounds)\b""").containsMatchIn(text)
        val hasOneBounce = Regex("""\bonce\b|\bone\s+bounce\b|\bexactly\s+one\s+(?:bounce|rebound)\b""").containsMatchIn(text)
        val hasGround = Regex("""\b(floor|ground)\b""").containsMatchIn(text)
        val hasRest = Regex("""\b(rest|rests|resting|settle|settles|settling|motionless|stationary)\b|\b(stays?|remains?)\s+still\b""").containsMatchIn(text)
        val excludesMultipleBounces = Regex("""\b(twice|two\s+bounces|2\s+bounces|multiple\s+bounces)\b""").containsMatchIn(text)
        // This constructor owns exactly one ball and a flat floor. Reject common extra subject
        // nouns and explicit second-object wording instead of silently omitting scene elements.
        val mentionsUnsupportedSubject = Regex(
            """\b(?:bird|birds|person|people|man|men|woman|women|child|children|dog|dogs|cat|cats|animal|animals|fish|car|cars|bike|bicycle|box|boxes|cube|cubes|robot|robots|tree|trees|plant|plants|flower|flowers|apple|apples|rock|rocks|character|characters|human|humans|spaceship|spaceships|sun|moon|cloud|clouds|table|chair|house|building|mountain|wall|road|boat|plane|airplane|helicopter|rocket|star|planet)\b""",
        ).containsMatchIn(text)
        val requestsAdditionalSubject = Regex(
            """\b(?:another|second|additional|extra|multiple|several|two|three)\s+(?:red\s+|blue\s+)?(?:subject|object|ball|thing)\b""",
        ).containsMatchIn(text)
        return hasSingleBall && hasRed && hasFall && hasBounce && hasOneBounce &&
            hasGround && hasRest && !excludesMultipleBounces &&
            !mentionsUnsupportedSubject && !requestsAdditionalSubject
    }

    private data class Pose(val centerY: Float, val scaleX: Float, val scaleY: Float, val description: String)
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
}

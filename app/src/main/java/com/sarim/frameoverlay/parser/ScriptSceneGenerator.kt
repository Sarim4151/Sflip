package com.sarim.frameoverlay.parser

import android.graphics.PointF
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.CameraEffect
import com.sarim.frameoverlay.model.CharacterSheet
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.EyeStyle
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.HairStyle
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.OutfitStyle
import com.sarim.frameoverlay.model.StrokeLayer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class ParsedScene(
    val index: Int,
    val title: String,
    val rawText: String,
    val frameCount: Int,
    val characterId: String? = null,
    val cameraEffect: CameraEffect = CameraEffect.STATIC
)

private enum class CameraShot {
    CLOSEUP,
    MEDIUM,
    FULL_BODY
}

object ScriptSceneGenerator {

    const val DEFAULT_SCRIPT =
        "Scene 1 (24f): Park bench trees rain. Aria walks with umbrella next to a cat and flower.\n" +
        "Scene 2 (24f): Space stars zoom in. Quantum atom with beaker and book.\n" +
        "Scene 3 (24f): Morning city clouds sun. Airplane flies above a bus."

    fun parseScenes(script: String, fps: Int = 24, defaultDurationSec: Float = 1.0f): List<ParsedScene> {
        val rawBlocks = script
            .replace("\r\n", "\n")
            .split(Regex("(?=^\\s*Scene\\s+\\d+)|\\n\\s*---\\s*\\n|\\n\\s*\\n", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE)))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val blocks = if (rawBlocks.isEmpty()) listOf(script.trim()).filter { it.isNotEmpty() } else rawBlocks
        val frameRegex = Regex("\\((\\d+)\\s*f(?:rames?)?\\)|(\\d+)\\s*frames?", RegexOption.IGNORE_CASE)
        val secRegex = Regex("\\((\\d+(?:\\.\\d+)?)\\s*s(?:ec)?\\)", RegexOption.IGNORE_CASE)

        return blocks.mapIndexed { idx, block ->
            val fMatch = frameRegex.find(block)
            val sMatch = secRegex.find(block)
            val defaultFrames = (defaultDurationSec * fps).toInt().coerceAtLeast(2)
            val count = when {
                fMatch != null -> fMatch.groupValues[1].toIntOrNull() ?: fMatch.groupValues[2].toIntOrNull() ?: defaultFrames
                sMatch != null -> ((sMatch.groupValues[1].toFloatOrNull() ?: defaultDurationSec) * fps).toInt()
                else -> defaultFrames
            }.coerceIn(2, 240)

            val lower = block.lowercase()
            val cam = when {
                lower.contains("zoom in") -> CameraEffect.ZOOM_IN
                lower.contains("pan right") -> CameraEffect.PAN_RIGHT
                lower.contains("pan left") -> CameraEffect.PAN_LEFT
                else -> CameraEffect.STATIC
            }

            val firstLine = block.lineSequence().firstOrNull()?.take(28)?.trim().orEmpty()
            val title = if (firstLine.startsWith("Scene", ignoreCase = true)) {
                firstLine.substringBefore(":").trim()
            } else {
                "Scene ${idx + 1}"
            }
            ParsedScene(idx, title, lower, count, cameraEffect = cam)
        }
    }

    /**
     * Renders from a semantic plan produced by LocalScriptBrain rather than scanning
     * the original screenplay for scene/action keywords. The current drawing vocabulary
     * is still bounded; this adapter is the bridge that will be replaced by subject-
     * specific construction and pose solvers as those systems land.
     */
    fun generateFromProductionPlan(plan: AnimationProductionPlan): AnimationProject {
        require(plan.scenes.isNotEmpty()) { "The semantic plan contains no scenes." }
        CharacterBible.clear()
        val scenes = plan.scenes.mapIndexed { index, scene ->
            val sceneShots = plan.shots.filter { it.sceneId == scene.id }
            val sceneActions = plan.actions.filter { it.sceneId == scene.id }
            val sceneSubjects = plan.subjects.filter { subject ->
                sceneActions.any { it.subjectId == subject.id } ||
                    plan.subjects.size == 1
            }
            val semanticDescription = buildString {
                append(scene.title)
                sceneShots.forEach { append(" ").append(it.description) }
                sceneSubjects.forEach { subject ->
                    append(" sflip_actor ")
                    append(subject.kind).append(" ")
                    append(subject.species.orEmpty()).append(" ")
                    append(subject.name).append(" ")
                    append(subject.visualIdentity)
                    append(" ")
                    append(subject.continuityLocks.joinToString(" "))
                }
                sceneActions.forEach { action ->
                    append(" ").append(action.actionName)
                    append(" ").append(action.motionIntent)
                    action.keyPoses.forEach { pose ->
                        append(" ").append(pose.description)
                        append(" ").append(pose.expression.orEmpty())
                    }
                }
            }.trim().lowercase()
            val camera = sceneShots.firstNotNullOfOrNull { shot ->
                val intent = shot.cameraIntent.orEmpty().lowercase()
                when {
                    "zoom" in intent || "push in" in intent || "dolly in" in intent -> CameraEffect.ZOOM_IN
                    "pan right" in intent -> CameraEffect.PAN_RIGHT
                    "pan left" in intent -> CameraEffect.PAN_LEFT
                    else -> null
                }
            } ?: CameraEffect.STATIC
            ParsedScene(
                index = index,
                title = scene.title,
                rawText = semanticDescription,
                frameCount = scene.endFrameExclusive - scene.startFrame,
                characterId = sceneSubjects.firstOrNull()?.id,
                cameraEffect = camera,
            )
        }
        return generateFromSpecs(
            name = plan.name,
            fps = plan.fps,
            scenes = scenes,
        )
    }

    fun generateFromScript(script: String, fps: Int = 24, defaultDurationSec: Float = 1.0f): AnimationProject {
        CharacterBible.clear()
        val scenes = parseScenes(script, fps, defaultDurationSec)
        if (scenes.isEmpty()) return FrameLoader.createSampleBouncingBall()
        return generateFromSpecs("Procedural Preview (${scenes.size} scenes, ${fps}fps)", fps, scenes)
    }

    fun generateFromSpecs(name: String, fps: Int, scenes: List<ParsedScene>): AnimationProject {
        val allFrames = mutableListOf<AnimationFrame>()
        for (scene in scenes) {
            val text = scene.rawText
            val sheet = CharacterBible.resolveOrLock(scene.characterId, text)
            for (f in 0 until scene.frameCount) {
                val rawT = if (scene.frameCount > 1) f / (scene.frameCount - 1f) else 0f
                val (bgStrokes, bgFills) = buildUniversalBackground(text, rawT)
                val (fgStrokes, fgFills) = buildUniversalForeground(text, sheet, rawT, f)

                val frame = applyCameraEffect(
                    AnimationFrame(
                        sceneIndex = scene.index,
                        sceneTitle = scene.title,
                        backgroundStrokes = bgStrokes,
                        backgroundFills = bgFills,
                        foregroundStrokes = fgStrokes,
                        foregroundFills = fgFills
                    ),
                    scene.cameraEffect,
                    rawT
                )
                allFrames.add(frame)
            }
        }
        return AnimationProject(name = "$name (${allFrames.size}f)", fps = fps, frames = allFrames)
    }

    private fun applyCameraEffect(frame: AnimationFrame, effect: CameraEffect, t: Float): AnimationFrame {
        if (effect == CameraEffect.STATIC) return frame
        fun tx(pt: PointF): PointF = when (effect) {
            CameraEffect.ZOOM_IN -> {
                val s = 1f + 0.18f * t
                PointF((0.5f + (pt.x - 0.5f) * s).coerceIn(0.02f, 0.98f), (0.5f + (pt.y - 0.5f) * s).coerceIn(0.02f, 0.98f))
            }
            CameraEffect.PAN_RIGHT -> PointF((pt.x - 0.06f * t).coerceIn(0.02f, 0.98f), pt.y)
            CameraEffect.PAN_LEFT -> PointF((pt.x + 0.06f * t).coerceIn(0.02f, 0.98f), pt.y)
            CameraEffect.STATIC -> pt
        }
        return frame.copy(
            backgroundStrokes = frame.backgroundStrokes.map { s -> s.copy(points = s.points.map(::tx)) },
            backgroundFills = frame.backgroundFills.map { fl -> fl.copy(point = tx(fl.point)) },
            foregroundStrokes = frame.foregroundStrokes.map { s -> s.copy(points = s.points.map(::tx)) },
            foregroundFills = frame.foregroundFills.map { fl -> fl.copy(point = tx(fl.point)) }
        )
    }

    private fun easeInOut(t: Float): Float = t * t * (3f - 2f * t)

    private fun detectShot(text: String): CameraShot = when {
        text.contains("closeup") || text.contains("close-up") || text.contains("portrait") ||
            text.contains("face") || text.contains("desk") || text.contains("sketch") ||
            text.contains("talk") || text.contains("speak") -> CameraShot.CLOSEUP
        text.contains("medium") || text.contains("waist") || text.contains("wave") -> CameraShot.MEDIUM
        else -> CameraShot.FULL_BODY
    }

    private fun buildUniversalBackground(text: String, t: Float): Pair<List<NormalizedStroke>, List<FillTarget>> {
        val strokes = mutableListOf<NormalizedStroke>()
        val fills = mutableListOf<FillTarget>()
        val drift = (t - 0.5f) * 0.04f

        val isSpace = text.contains("space") || text.contains("galaxy") || text.contains("cosmos") ||
            text.contains("atom") || text.contains("dna") || text.contains("solar") || text.contains("cell")
        val isIndoor = text.contains("room") || text.contains("classroom") || text.contains("bedroom") ||
            text.contains("house") || text.contains("indoor") || text.contains("office") ||
            text.contains("desk") || text.contains("dojo")

        if (isSpace) {
            strokes.add(bgStroke(rectPoints(0.02f, 0.02f, 0.98f, 0.98f), 210L))
            fills.add(FillTarget(PointF(0.08f, 0.08f), StrokeLayer.BACKGROUND, ColorRole.SKY_BG))
            SceneAssetLibrary.addEverydayBackgroundProps(text, 0.90f, t, strokes, fills)
            return strokes to fills
        }

        val groundY = when {
            isIndoor -> 0.84f
            text.contains("rooftop") -> 0.74f
            text.contains("ocean") || text.contains("sea") || text.contains("beach") -> 0.72f
            else -> 0.78f
        }

        strokes.add(bgStroke(rectPoints(0.02f, 0.02f, 0.98f, groundY), 220L))
        fills.add(FillTarget(PointF(0.10f, 0.12f), StrokeLayer.BACKGROUND, if (isIndoor) ColorRole.GROUND_PROP else ColorRole.SKY_BG))
        strokes.add(bgStroke(rectPoints(0.02f, groundY, 0.98f, 0.98f), 200L))
        fills.add(FillTarget(PointF(0.50f, (groundY + 0.97f) / 2f), StrokeLayer.BACKGROUND, ColorRole.GROUND_PROP))

        if (isIndoor) {
            if (text.contains("window") || text.contains("curtain") || text.contains("classroom") || text.contains("room")) {
                strokes.add(bgStroke(rectPoints(0.32f, 0.08f, 0.76f, 0.72f), 200L))
                fills.add(FillTarget(PointF(0.54f, 0.25f), StrokeLayer.BACKGROUND, ColorRole.SKY_BG))
                strokes.add(bgStroke(listOf(PointF(0.54f, 0.08f), PointF(0.54f, 0.72f)), 130L))
                strokes.add(bgStroke(listOf(PointF(0.32f, 0.40f), PointF(0.76f, 0.40f)), 130L))
            }
            if (text.contains("curtain")) {
                strokes.add(bgStroke(rectPoints(0.24f, 0.06f, 0.34f, 0.76f), 170L))
                fills.add(FillTarget(PointF(0.29f, 0.35f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
                strokes.add(bgStroke(rectPoints(0.74f, 0.06f, 0.84f, 0.76f), 170L))
                fills.add(FillTarget(PointF(0.79f, 0.35f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
            }
            if (text.contains("monitor") || text.contains("computer")) {
                strokes.add(bgStroke(listOf(PointF(0.86f, 0.10f), PointF(0.97f, 0.10f), PointF(0.97f, 0.74f), PointF(0.86f, 0.68f), PointF(0.86f, 0.10f)), 180L))
                fills.add(FillTarget(PointF(0.91f, 0.40f), StrokeLayer.BACKGROUND, ColorRole.OUTLINE))
            }
        }

        SceneAssetLibrary.addEverydayBackgroundProps(text, groundY, t, strokes, fills)

        if (text.contains("mountain") || text.contains("hill") || text.contains("cliff")) {
            strokes.add(bgStroke(listOf(PointF(0.03f, groundY), PointF(0.24f, 0.40f), PointF(0.46f, 0.63f), PointF(0.70f, 0.34f), PointF(0.97f, groundY), PointF(0.03f, groundY)), 240L))
            fills.add(FillTarget(PointF(0.24f, 0.60f), StrokeLayer.BACKGROUND, ColorRole.GROUND_PROP))
            fills.add(FillTarget(PointF(0.70f, 0.56f), StrokeLayer.BACKGROUND, ColorRole.GROUND_PROP))
        }

        if (text.contains("city") || text.contains("building") || text.contains("street") || text.contains("rooftop")) {
            listOf(Triple(0.06f, 0.20f, 0.44f), Triple(0.24f, 0.42f, 0.32f), Triple(0.48f, 0.66f, 0.40f), Triple(0.72f, 0.92f, 0.28f)).forEach { (l, r, top) ->
                strokes.add(bgStroke(rectPoints(l, top, r, groundY), 190L))
                fills.add(FillTarget(PointF((l + r) / 2f, (top + groundY) / 2f), StrokeLayer.BACKGROUND, ColorRole.GROUND_PROP))
            }
            if (text.contains("rooftop")) {
                strokes.add(bgStroke(listOf(PointF(0.02f, groundY - 0.10f), PointF(0.98f, groundY - 0.10f)), 150L))
                listOf(0.15f, 0.38f, 0.62f, 0.85f).forEach { px -> strokes.add(bgStroke(listOf(PointF(px, groundY - 0.10f), PointF(px, groundY)), 100L)) }
            }
        }

        if (text.contains("forest") || text.contains("tree") || text.contains("park") || text.contains("jungle")) {
            listOf(0.14f, 0.86f).forEach { tx ->
                strokes.add(bgStroke(rectPoints(tx - 0.02f, 0.56f, tx + 0.02f, groundY), 150L))
                strokes.add(bgStroke(listOf(PointF(tx - 0.09f, 0.56f), PointF(tx, 0.34f), PointF(tx + 0.09f, 0.56f), PointF(tx - 0.09f, 0.56f)), 190L))
                fills.add(FillTarget(PointF(tx, 0.48f), StrokeLayer.BACKGROUND, ColorRole.GROUND_PROP))
            }
        }

        if (text.contains("ocean") || text.contains("sea") || text.contains("water") || text.contains("river")) {
            val wavePts = (0..12).map { i -> PointF(0.04f + (i / 12f) * 0.92f, groundY + 0.04f + 0.018f * sin(i * 1.1f + t * 2f * PI.toFloat())) }
            strokes.add(bgStroke(wavePts, 180L))
        }

        if (text.contains("moon") || text.contains("night")) {
            strokes.add(bgStroke(circlePoints(0.82f, 0.16f, 0.055f, 14), 160L))
            fills.add(FillTarget(PointF(0.82f, 0.16f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
        } else if (text.contains("sun") || text.contains("sunset") || text.contains("morning") || !isIndoor) {
            strokes.add(bgStroke(circlePoints(0.20f, 0.18f, 0.062f, 14), 160L))
            fills.add(FillTarget(PointF(0.20f, 0.18f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
        }

        if (text.contains("cloud") || text.contains("sky") || text.contains("sunset")) {
            val cx = (0.55f + drift).coerceIn(0.22f, 0.78f)
            strokes.add(bgStroke(listOf(PointF(cx - 0.09f, 0.22f), PointF(cx - 0.05f, 0.16f), PointF(cx + 0.02f, 0.15f), PointF(cx + 0.08f, 0.19f), PointF(cx + 0.10f, 0.23f), PointF(cx - 0.09f, 0.22f)), 180L))
            fills.add(FillTarget(PointF(cx, 0.19f), StrokeLayer.BACKGROUND, ColorRole.ACCENT))
        }

        if (text.contains("rain") || text.contains("storm")) {
            listOf(0.18f, 0.36f, 0.54f, 0.72f, 0.88f).forEachIndexed { i, rx ->
                val ry = 0.18f + ((t + i * 0.23f) % 1f) * 0.45f
                strokes.add(bgStroke(listOf(PointF(rx, ry), PointF(rx - 0.02f, ry + 0.07f)), 95L))
            }
        }

        return strokes to fills
    }

    private fun buildUniversalForeground(
        text: String,
        sheet: CharacterSheet,
        rawT: Float,
        frameIndex: Int
    ): Pair<List<NormalizedStroke>, List<FillTarget>> {
        // 1. Check Custom Premade Vector Stamp from AssetBank first
        AssetBank.getAllStamps().firstOrNull { text.contains(it.id) || text.contains(it.name.lowercase()) }?.let { stamp ->
            val dx = (rawT - 0.5f) * 0.16f
            val shiftedStrokes = stamp.strokes.map { s -> s.copy(points = s.points.map { PointF((it.x + dx).coerceIn(0.02f, 0.98f), it.y) }) }
            val shiftedFills = stamp.fills.map { f -> f.copy(point = PointF((f.point.x + dx).coerceIn(0.02f, 0.98f), f.point.y)) }
            return shiftedStrokes to shiftedFills
        }

        // 2. Check Science Subjects
        SceneAssetLibrary.buildScienceSubjectIfMatched(text, rawT)?.let { return it }

        val strokes = mutableListOf<NormalizedStroke>()
        val fills = mutableListOf<FillTarget>()
        val t = easeInOut(rawT)
        val rightToLeft = text.contains("right to left") || text.contains("leftward")
        val facing = if (rightToLeft) -1f else 1f
        val isBlinking = (frameIndex % 24) in 20..21
        val isTalking = text.contains("talk") || text.contains("speak") || text.contains("shout")

        // Always append any matched objects from the 50+ ObjectCatalog
        ObjectCatalog.appendMatchedObjects(text, rawT, strokes, fills)

        // If scene is purely vehicles/objects without human character keywords, return the composed objects
        val mentionsHuman = text.contains("kai") || text.contains("aria") || text.contains("luna") ||
            text.contains("sensei") || text.contains("boy") || text.contains("girl") ||
            text.contains("hero") || text.contains("warrior") || text.contains("walk") ||
            text.contains("run") || text.contains("wave") || text.contains("jump") ||
            text.contains("talk") || text.contains("sketch") || text.contains("slash") ||
            text.contains("sflip_actor")

        if (!mentionsHuman && strokes.isNotEmpty()) {
            return strokes to fills
        }

        val shot = detectShot(text)
        val mouthOpen = isTalking && ((frameIndex / 3) % 2 == 1)

        if (shot == CameraShot.CLOSEUP) {
            val breathe = 0.008f * sin(rawT * 2f * PI.toFloat())
            val headCx = 0.50f; val headCy = 0.42f + breathe
            strokes.add(fgStroke(listOf(PointF(0.22f, 0.86f), PointF(0.28f, 0.62f + breathe), PointF(0.42f, 0.56f + breathe), PointF(0.58f, 0.56f + breathe), PointF(0.72f, 0.62f + breathe), PointF(0.78f, 0.86f), PointF(0.22f, 0.86f)), 240L))
            fills.add(FillTarget(PointF(0.50f, 0.72f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
            addConsistentAnimeHead(strokes, fills, sheet, headCx, headCy, 1.60f * sheet.headScale, 1f, isBlinking, mouthOpen, text.contains("angry"), text.contains("happy") || text.contains("smile"), text.contains("surprised"))
            return strokes to fills
        }

        val isWaving = text.contains("wave") || text.contains("greet")
        val isJumping = text.contains("jump") || text.contains("leap")
        val isRunning = text.contains("run") || text.contains("dash") || text.contains("sprint")
        val hasSword = text.contains("sword") || text.contains("slash") || text.contains("fight") || text.contains("attack")
        val isPunch = text.contains("punch") || text.contains("kick")
        val isIdle = isWaving || isTalking || text.contains("idle") || text.contains("stand")

        val xPos = when {
            isIdle -> 0.50f
            rightToLeft -> 0.76f - 0.52f * t
            else -> 0.24f + 0.52f * t
        }
        val bob = if (isIdle) 0.006f * sin(rawT * 2f * PI.toFloat()) else 0.014f * abs(sin(rawT * 4f * PI.toFloat()))
        val jumpOffset = if (isJumping) -0.16f * sin(rawT * PI.toFloat()) else 0f

        val scale = if (shot == CameraShot.MEDIUM) 1.25f else 1.0f
        val hipY = (if (shot == CameraShot.MEDIUM) 0.78f else 0.62f) + jumpOffset - bob
        val shoulderY = hipY - 0.14f * scale
        val headY = shoulderY - 0.09f * scale
        val cycle = rawT * (if (isRunning) 4f else 2f) * 2f * PI.toFloat()

        if (sheet.hasCape) {
            val flutter = 0.03f * sin(rawT * 4f * PI.toFloat())
            strokes.add(fgStroke(listOf(PointF(xPos - 0.04f * facing * scale, shoulderY), PointF(xPos - 0.14f * facing * scale + flutter, hipY + 0.09f), PointF(xPos - 0.02f * facing * scale, hipY + 0.05f), PointF(xPos - 0.04f * facing * scale, shoulderY)), 190L))
            fills.add(FillTarget(PointF(xPos - 0.08f * facing * scale, shoulderY + 0.09f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))
        }

        if (shot == CameraShot.FULL_BODY) {
            val thighLen = 0.08f; val shinLen = 0.08f
            val legAmp = if (isIdle) 0.05f else if (isRunning) 0.68f else 0.44f
            listOf(1f, -1f).forEach { phaseSign ->
                val hipAngle = if (isPunch && phaseSign > 0f) (-0.9f * sin(rawT * PI.toFloat())) else legAmp * sin(cycle) * phaseSign
                val kneeBend = (0.35f * (1f - cos(cycle * phaseSign))).coerceAtLeast(0.05f)
                val hip = PointF(xPos + phaseSign * 0.015f, hipY)
                val knee = PointF(hip.x + thighLen * sin(hipAngle) * facing, hip.y + thighLen * cos(hipAngle))
                val foot = PointF(knee.x + shinLen * sin(hipAngle - kneeBend) * facing, (knee.y + shinLen * cos(hipAngle - kneeBend)).coerceAtMost(0.79f))
                strokes.add(fgStroke(buildLimbHull(hip, knee, 0.022f, 0.017f), 145L))
                fills.add(FillTarget(PointF((hip.x + knee.x) / 2f, (hip.y + knee.y) / 2f), StrokeLayer.FOREGROUND, ColorRole.GROUND_PROP))
                strokes.add(fgStroke(buildLimbHull(knee, foot, 0.017f, 0.013f), 145L))
                fills.add(FillTarget(PointF((knee.x + foot.x) / 2f, (knee.y + foot.y) / 2f), StrokeLayer.FOREGROUND, ColorRole.GROUND_PROP))
            }
        }

        val shoulderHalfW = 0.045f * scale * sheet.torsoWidthScale
        val hipHalfW = (if (sheet.outfitStyle == OutfitStyle.SCHOOL_UNIFORM || sheet.isFemale) 0.070f else 0.052f) * scale * sheet.torsoWidthScale
        strokes.add(fgStroke(listOf(PointF(xPos - shoulderHalfW, shoulderY), PointF(xPos + shoulderHalfW, shoulderY), PointF(xPos + hipHalfW, hipY + 0.02f), PointF(xPos - hipHalfW, hipY + 0.02f), PointF(xPos - shoulderHalfW, shoulderY)), 200L))
        fills.add(FillTarget(PointF(xPos, (shoulderY + hipY) / 2f), StrokeLayer.FOREGROUND, ColorRole.ACCENT))

        val armAmp = if (isIdle) 0.08f else 0.48f
        val backAngle = -armAmp * sin(cycle)
        val bShoulder = PointF(xPos - shoulderHalfW * 0.9f, shoulderY + 0.015f)
        val bElbow = PointF(bShoulder.x + 0.062f * scale * sin(backAngle) * facing, bShoulder.y + 0.062f * scale * cos(backAngle))
        val bHand = PointF(bElbow.x + 0.055f * scale * sin(backAngle + 0.35f) * facing, bElbow.y + 0.055f * scale * cos(backAngle + 0.35f))
        strokes.add(fgStroke(buildLimbHull(bShoulder, bElbow, 0.018f * scale, 0.015f * scale), 140L))
        strokes.add(fgStroke(buildLimbHull(bElbow, bHand, 0.014f * scale, 0.011f * scale), 140L))

        val frontAngle = when {
            isWaving -> 2.3f + 0.45f * sin(rawT * 6f * PI.toFloat())
            hasSword -> -1.1f + 2.1f * easeInOut(rawT)
            isPunch -> 1.4f * sin(rawT * PI.toFloat())
            else -> armAmp * sin(cycle)
        }
        val fShoulder = PointF(xPos + shoulderHalfW * 0.9f, shoulderY + 0.015f)
        val fElbow = PointF(fShoulder.x + 0.062f * scale * sin(frontAngle) * facing, fShoulder.y + 0.062f * scale * cos(frontAngle))
        val fHand = PointF(fElbow.x + 0.055f * scale * sin(frontAngle + 0.35f) * facing, fElbow.y + 0.055f * scale * cos(frontAngle + 0.35f))
        strokes.add(fgStroke(buildLimbHull(fShoulder, fElbow, 0.018f * scale, 0.015f * scale), 140L))
        strokes.add(fgStroke(buildLimbHull(fElbow, fHand, 0.014f * scale, 0.011f * scale), 140L))

        if (hasSword) {
            val tip = PointF(fHand.x + 0.14f * sin(frontAngle + 0.7f) * facing, fHand.y + 0.14f * cos(frontAngle + 0.7f))
            strokes.add(fgStroke(buildLimbHull(fHand, tip, 0.010f, 0.003f), 160L))
        }

        addConsistentAnimeHead(strokes, fills, sheet, xPos, headY, scale * sheet.headScale, facing, isBlinking, mouthOpen, text.contains("angry") || hasSword, text.contains("happy") || text.contains("smile") || isWaving, text.contains("surprised"))
        return strokes to fills
    }

    private fun addConsistentAnimeHead(
        strokes: MutableList<NormalizedStroke>,
        fills: MutableList<FillTarget>,
        sheet: CharacterSheet,
        cx: Float, cy: Float, scale: Float, facing: Float,
        isBlinking: Boolean, mouthOpen: Boolean, isAngry: Boolean, isHappy: Boolean, isSurprised: Boolean
    ) {
        val rx = 0.068f * scale; val ry = 0.072f * scale
        val face = listOf(PointF(cx - rx * 0.92f, cy - ry * 0.30f), PointF(cx - rx * 0.88f, cy + ry * 0.42f), PointF(cx - rx * 0.28f, cy + ry * 0.94f), PointF(cx + rx * 0.28f, cy + ry * 0.94f), PointF(cx + rx * 0.88f, cy + ry * 0.42f), PointF(cx + rx * 0.92f, cy - ry * 0.30f), PointF(cx, cy - ry * 0.85f), PointF(cx - rx * 0.92f, cy - ry * 0.30f))
        strokes.add(fgStroke(face, 200L))
        fills.add(FillTarget(PointF(cx, cy + ry * 0.35f), StrokeLayer.FOREGROUND, ColorRole.CHARACTER))

        val sideDrop = when (sheet.hairStyle) {
            HairStyle.LONG_FLOWING -> ry * 1.25f
            HairStyle.BOB_CUT -> ry * 0.85f
            HairStyle.PONYTAIL -> ry * 0.55f
            HairStyle.SIDE_PART, HairStyle.SPIKY_BANGS -> ry * 0.42f
        }
        val hair = listOf(PointF(cx - rx * 1.15f, cy + sideDrop), PointF(cx - rx * 1.08f, cy - ry * 0.35f), PointF(cx - rx * 0.65f, cy - ry * 1.05f), PointF(cx, cy - ry * 1.15f), PointF(cx + rx * 0.68f, cy - ry * 1.02f), PointF(cx + rx * 1.08f, cy - ry * 0.35f), PointF(cx + rx * 1.15f, cy + sideDrop), PointF(cx + rx * 0.88f, cy + ry * 0.08f), PointF(cx + rx * 0.55f, cy - ry * 0.38f), PointF(cx + rx * 0.25f, cy - ry * 0.12f), PointF(cx, cy - ry * 0.38f), PointF(cx - rx * 0.32f, cy - ry * 0.10f), PointF(cx - rx * 0.65f, cy - ry * 0.35f), PointF(cx - rx * 0.88f, cy + ry * 0.08f), PointF(cx - rx * 1.15f, cy + sideDrop))
        strokes.add(fgStroke(hair, 240L))
        fills.add(FillTarget(PointF(cx, cy - ry * 0.72f), StrokeLayer.FOREGROUND, ColorRole.OUTLINE))

        val eyeY = cy + ry * 0.06f; val eyeDx = rx * 0.36f * facing
        val baseEyeScale = when (sheet.eyeStyle) { EyeStyle.LARGE -> 1.18f; EyeStyle.SHARP -> 0.90f; EyeStyle.STANDARD -> 1.0f }
        val eyeScale = baseEyeScale * if (isSurprised) 1.20f else 1.0f
        listOf(-1f, 1f).forEach { side ->
            val ex = cx + side * eyeDx
            if (isBlinking) {
                strokes.add(fgStroke(listOf(PointF(ex - rx * 0.16f, eyeY), PointF(ex + rx * 0.16f, eyeY)), 100L))
            } else {
                strokes.add(fgStroke(circlePoints(ex, eyeY, rx * 0.16f * eyeScale, 10), 130L))
                strokes.add(fgStroke(circlePoints(ex + facing * rx * 0.03f, eyeY, rx * 0.07f, 8), 100L))
            }
            val browSlope = if (isAngry || sheet.eyeStyle == EyeStyle.SHARP) side * 0.06f * ry else -0.02f * ry
            strokes.add(fgStroke(listOf(PointF(ex - rx * 0.18f, eyeY - ry * 0.26f - browSlope), PointF(ex + rx * 0.18f, eyeY - ry * 0.26f + browSlope)), 100L))
        }

        val mouthY = cy + ry * 0.56f
        if (mouthOpen || isSurprised) {
            strokes.add(fgStroke(circlePoints(cx, mouthY + ry * 0.04f, rx * 0.11f, 10), 110L))
        } else {
            val smileDip = if (isHappy) ry * 0.10f else if (isAngry) -ry * 0.06f else ry * 0.03f
            strokes.add(fgStroke(listOf(PointF(cx - rx * 0.20f, mouthY), PointF(cx, mouthY + smileDip), PointF(cx + rx * 0.20f, mouthY)), 110L))
        }
    }

    private fun buildLimbHull(a: PointF, b: PointF, ra: Float, rb: Float): List<PointF> {
        val angle = atan2((b.y - a.y).toDouble(), (b.x - a.x).toDouble())
        val perpX = (-sin(angle)).toFloat(); val perpY = cos(angle).toFloat()
        return listOf(PointF(a.x + perpX * ra, a.y + perpY * ra), PointF(b.x + perpX * rb, b.y + perpY * rb), PointF(b.x - perpX * rb, b.y - perpY * rb), PointF(a.x - perpX * ra, a.y - perpY * ra), PointF(a.x + perpX * ra, a.y + perpY * ra))
    }

    private fun rectPoints(l: Float, t: Float, r: Float, b: Float): List<PointF> = listOf(PointF(l, t), PointF(r, t), PointF(r, b), PointF(l, b), PointF(l, t))

    private fun circlePoints(cx: Float, cy: Float, r: Float, steps: Int): List<PointF> =
        (0..steps).map { i ->
            val a = (2.0 * PI * i) / steps.toDouble()
            PointF((cx + r * cos(a).toFloat()).coerceIn(0.02f, 0.98f), (cy + r * sin(a).toFloat()).coerceIn(0.02f, 0.98f))
        }

    private fun bgStroke(pts: List<PointF>, durationMs: Long): NormalizedStroke =
        NormalizedStroke(pts.map { PointF(it.x.coerceIn(0.02f, 0.98f), it.y.coerceIn(0.02f, 0.98f)) }, durationMs, StrokeLayer.BACKGROUND, ColorRole.OUTLINE)

    private fun fgStroke(pts: List<PointF>, durationMs: Long): NormalizedStroke =
        NormalizedStroke(pts.map { PointF(it.x.coerceIn(0.02f, 0.98f), it.y.coerceIn(0.02f, 0.98f)) }, durationMs, StrokeLayer.FOREGROUND, ColorRole.OUTLINE)
}

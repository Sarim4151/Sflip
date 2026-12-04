package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.PointF
import android.net.Uri
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.CameraEffect
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.FlipaClipDrawConfig
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.PremadeVectorAsset
import com.sarim.frameoverlay.model.StrokeLayer
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

sealed class LoadedAnimationDocument {
    data class VectorProject(val project: AnimationProject) : LoadedAnimationDocument()
    data class ProductionPlan(val plan: AnimationProductionPlan) : LoadedAnimationDocument()
}

object FrameLoader {

    @Volatile
    var currentProject: AnimationProject = AnimationProject(
        name = "Untitled Animation",
        fps = 24,
        frames = emptyList()
    )
        private set

    @Volatile
    var currentProductionPlan: AnimationProductionPlan? = null
        private set

    @Volatile
    var drawConfig: FlipaClipDrawConfig = FlipaClipDrawConfig()

    fun setProject(project: AnimationProject) {
        currentProject = project
    }

    fun setProductionPlan(plan: AnimationProductionPlan?) {
        currentProductionPlan = plan
    }

    fun loadDocumentFromUri(context: Context, uri: Uri): Result<LoadedAnimationDocument> = runCatching {
        val text = context.contentResolver.openInputStream(uri)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("Unable to read file")

        val trimmed = text.trim()
        if (trimmed.startsWith("{") && AnimationProductionPlanJsonParser.isProductionPlanJson(trimmed)) {
            val plan = AnimationProductionPlanJsonParser.parse(trimmed)
            currentProductionPlan = plan
            return@runCatching LoadedAnimationDocument.ProductionPlan(plan)
        }
        LoadedAnimationDocument.VectorProject(loadProjectFromText(trimmed))
    }

    fun loadFromUri(context: Context, uri: Uri): Result<AnimationProject> = runCatching {
        val text = context.contentResolver.openInputStream(uri)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("Unable to read file")

        loadProjectFromText(text.trim())
    }

    private fun loadProjectFromText(trimmed: String): AnimationProject {
        val project = when {
            trimmed.startsWith("{") -> parseJson(trimmed)
            trimmed.contains("<svg", ignoreCase = true) -> parseSvgAsSingleFrame(trimmed)
            else -> ScriptSceneGenerator.generateFromScript(trimmed, fps = 24)
        }
        currentProject = project
        project.frames.firstOrNull()?.let { first ->
            if (first.foregroundStrokes.isNotEmpty()) {
                val stampId = project.name.lowercase().replace(Regex("[^a-z0-9_]"), "_").take(24)
                AssetBank.autoSaveStamp(PremadeVectorAsset(stampId, project.name, first.foregroundStrokes, first.foregroundFills))
            }
        }
        return project
    }

    fun importAsPremadeStamp(context: Context, uri: Uri, stampName: String): Result<PremadeVectorAsset> = runCatching {
        val proj = loadFromUri(context, uri).getOrThrow()
        val first = proj.frames.firstOrNull() ?: error("File has no strokes")
        val id = stampName.lowercase().replace(Regex("[^a-z0-9_]"), "_").ifBlank { "custom_stamp" }
        val asset = PremadeVectorAsset(
            id = id,
            name = stampName.ifBlank { proj.name },
            strokes = first.backgroundStrokes + first.foregroundStrokes,
            fills = first.backgroundFills + first.foregroundFills
        )
        AssetBank.saveStamp(context, asset)
        asset
    }

    fun parseJson(jsonText: String): AnimationProject {
        val root = JSONObject(jsonText)
        val name = root.optString("name", "Imported Project")
        val fps = root.optInt("fps", 24).coerceIn(1, 60)

        if (root.has("drawing")) {
            // Google Quick, Draw! 345-object vector stroke JSON format
            val word = root.optString("word", name)
            val drawingArr = root.getJSONArray("drawing")
            val strokes = buildList {
                for (i in 0 until drawingArr.length()) {
                    val strokePair = drawingArr.getJSONArray(i)
                    val xs = strokePair.getJSONArray(0)
                    val ys = strokePair.getJSONArray(1)
                    val pts = (0 until minOf(xs.length(), ys.length())).map { k ->
                        PointF((xs.getDouble(k).toFloat() / 255f).coerceIn(0.05f, 0.95f), (ys.getDouble(k).toFloat() / 255f).coerceIn(0.05f, 0.95f))
                    }
                    if (pts.size >= 2) add(NormalizedStroke(pts, (pts.size * 14L).coerceIn(110L, 380L), StrokeLayer.FOREGROUND))
                }
            }
            val stampId = word.lowercase().replace(Regex("[^a-z0-9_]"), "_")
            AssetBank.autoSaveStamp(PremadeVectorAsset(stampId, word, strokes, emptyList()))
            return AnimationProject("QuickDraw: $word", fps, listOf(AnimationFrame(0, word, foregroundStrokes = strokes)))
        }

        if (root.has("scenes")) {
            CharacterBible.clear()
            CharacterBible.loadFromJson(root.optJSONObject("characters"))

            val scenesArr = root.getJSONArray("scenes")
            val specs = buildList {
                for (i in 0 until scenesArr.length()) {
                    val obj = scenesArr.getJSONObject(i)
                    val title = obj.optString("title", "Scene ${i + 1}")
                    val charId = obj.optString("characterId", "").takeIf { it.isNotBlank() }
                    val camEffect = runCatching {
                        CameraEffect.valueOf(obj.optString("cameraEffect", "STATIC").uppercase())
                    }.getOrDefault(CameraEffect.STATIC)
                    val frameCount = if (obj.has("frames")) {
                        obj.getInt("frames")
                    } else {
                        val dur = obj.optDouble("durationSec", 1.0)
                        (dur * fps).toInt().coerceAtLeast(2)
                    }
                    val desc = buildString {
                        append(obj.optString("background", ""))
                        append(" ")
                        append(obj.optString("character", ""))
                        append(" ")
                        append(obj.optString("action", ""))
                        append(" ")
                        append(obj.optString("direction", "").replace("_", " "))
                        append(" ")
                        append(obj.optString("mood", ""))
                        append(" ")
                        append(obj.optString("camera", ""))
                    }.trim()
                    add(
                        ParsedScene(
                            index = i,
                            title = title,
                            rawText = desc.lowercase(),
                            frameCount = frameCount.coerceIn(2, 240),
                            characterId = charId,
                            cameraEffect = camEffect
                        )
                    )
                }
            }
            return ScriptSceneGenerator.generateFromSpecs(name, fps, specs)
        }

        val framesJson = root.getJSONArray("frames")
        val frames = buildList {
            for (f in 0 until framesJson.length()) {
                val frameObj = framesJson.getJSONObject(f)
                val sceneIdx = frameObj.optInt("sceneIndex", 0)
                val sceneTitle = frameObj.optString("sceneTitle", "Scene ${sceneIdx + 1}")

                val bgStrokes = parseStrokeArray(frameObj.optJSONArray("backgroundStrokes"), StrokeLayer.BACKGROUND)
                val bgFills = parseFillArray(frameObj.optJSONArray("backgroundFills"), StrokeLayer.BACKGROUND)
                val fgStrokes = parseStrokeArray(
                    frameObj.optJSONArray("foregroundStrokes") ?: frameObj.optJSONArray("strokes"),
                    StrokeLayer.FOREGROUND
                )
                val fgFills = parseFillArray(
                    frameObj.optJSONArray("foregroundFills") ?: frameObj.optJSONArray("fills"),
                    StrokeLayer.FOREGROUND
                )
                add(
                    AnimationFrame(
                        sceneIndex = sceneIdx,
                        sceneTitle = sceneTitle,
                        backgroundStrokes = bgStrokes,
                        backgroundFills = bgFills,
                        foregroundStrokes = fgStrokes,
                        foregroundFills = fgFills
                    )
                )
            }
        }
        return AnimationProject(name, fps, frames)
    }

    private fun parseStrokeArray(array: JSONArray?, layer: StrokeLayer): List<NormalizedStroke> {
        if (array == null) return emptyList()
        return buildList {
            for (s in 0 until array.length()) {
                val strokeObj = array.getJSONObject(s)
                val duration = strokeObj.optLong("durationMs", 200L)
                val roleName = strokeObj.optString("colorRole", "OUTLINE")
                val role = runCatching { ColorRole.valueOf(roleName.uppercase()) }.getOrDefault(ColorRole.OUTLINE)
                val layerIndex = if (strokeObj.has("layerIndex")) strokeObj.optInt("layerIndex", Int.MIN_VALUE) else null
                val ptsJson = strokeObj.optJSONArray("points") ?: continue
                val pts = buildList {
                    for (p in 0 until ptsJson.length()) {
                        val ptObj = ptsJson.getJSONObject(p)
                        add(PointF(ptObj.getDouble("x").toFloat(), ptObj.getDouble("y").toFloat()))
                    }
                }
                if (pts.size >= 2) add(NormalizedStroke(pts, duration, layer, role, layerIndex))
            }
        }
    }

    private fun parseFillArray(array: JSONArray?, layer: StrokeLayer): List<FillTarget> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val x = obj.getDouble("x").toFloat()
                val y = obj.getDouble("y").toFloat()
                val roleName = obj.optString("colorRole", if (layer == StrokeLayer.BACKGROUND) "SKY_BG" else "CHARACTER")
                val role = runCatching { ColorRole.valueOf(roleName.uppercase()) }.getOrDefault(ColorRole.CHARACTER)
                val layerIndex = if (obj.has("layerIndex")) obj.optInt("layerIndex", Int.MIN_VALUE) else null
                add(FillTarget(PointF(x, y), layer, role, layerIndex))
            }
        }
    }

    fun parseSvgAsSingleFrame(svgText: String): AnimationProject {
        val viewBoxMatch = Regex("viewBox\\s*=\\s*[\"']([^\"']+)[\"']").find(svgText)
        var vbMinX = 0f; var vbMinY = 0f; var vbW = 100f; var vbH = 100f
        if (viewBoxMatch != null) {
            val nums = viewBoxMatch.groupValues[1].trim().split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
            if (nums.size == 4) {
                vbMinX = nums[0]; vbMinY = nums[1]; vbW = max(1f, nums[2]); vbH = max(1f, nums[3])
            }
        }
        val pathRegex = Regex("<path[^>]*\\sd\\s*=\\s*[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
        val rawStrokes = mutableListOf<List<PointF>>()
        for (match in pathRegex.findAll(svgText)) {
            rawStrokes.addAll(parseSvgPathData(match.groupValues[1]))
        }
        val normalized = rawStrokes.mapNotNull { pts ->
            if (pts.size < 2) null
            else NormalizedStroke(
                points = pts.map { pt -> PointF(((pt.x - vbMinX) / vbW).coerceIn(0f, 1f), ((pt.y - vbMinY) / vbH).coerceIn(0f, 1f)) },
                durationMs = (pts.size * 14L).coerceIn(140L, 450L),
                layer = StrokeLayer.FOREGROUND
            )
        }
        return AnimationProject("SVG Import", 24, listOf(AnimationFrame(0, "SVG", foregroundStrokes = normalized)))
    }

    private fun parseSvgPathData(d: String): List<List<PointF>> {
        val tokens = Regex("[a-zA-Z]|[-+]?(?:\\d*\\.\\d+|\\d+)(?:[eE][-+]?\\d+)?").findAll(d).map { it.value }.toList()
        val strokes = mutableListOf<MutableList<PointF>>()
        var current = mutableListOf<PointF>()
        var idx = 0; var cmd = ' '; var curX = 0f; var curY = 0f; var startX = 0f; var startY = 0f
        fun nextFloat(): Float? = tokens.getOrNull(idx)?.toFloatOrNull()?.also { idx++ }
        while (idx < tokens.size) {
            val token = tokens[idx]
            if (token.length == 1 && token[0].isLetter()) {
                cmd = token[0]; idx++
                if (cmd == 'Z' || cmd == 'z') {
                    if (current.isNotEmpty()) { current.add(PointF(startX, startY)); curX = startX; curY = startY }
                    continue
                }
            }
            when (cmd) {
                'M', 'm' -> {
                    val x = nextFloat() ?: break; val y = nextFloat() ?: break
                    if (current.size >= 2) strokes.add(current)
                    curX = if (cmd == 'm') curX + x else x; curY = if (cmd == 'm') curY + y else y
                    startX = curX; startY = curY
                    current = mutableListOf(PointF(curX, curY))
                    cmd = if (cmd == 'm') 'l' else 'L'
                }
                'L', 'l' -> {
                    val x = nextFloat() ?: break; val y = nextFloat() ?: break
                    curX = if (cmd == 'l') curX + x else x; curY = if (cmd == 'l') curY + y else y
                    current.add(PointF(curX, curY))
                }
                'H', 'h' -> { val x = nextFloat() ?: break; curX = if (cmd == 'h') curX + x else x; current.add(PointF(curX, curY)) }
                'V', 'v' -> { val y = nextFloat() ?: break; curY = if (cmd == 'v') curY + y else y; current.add(PointF(curX, curY)) }
                'Q', 'q' -> {
                    val cx = nextFloat() ?: break; val cy = nextFloat() ?: break; val x = nextFloat() ?: break; val y = nextFloat() ?: break
                    val acx = if (cmd == 'q') curX + cx else cx; val acy = if (cmd == 'q') curY + cy else cy
                    val ax = if (cmd == 'q') curX + x else x; val ay = if (cmd == 'q') curY + y else y
                    for (s in 1..8) {
                        val t = s / 8f; val u = 1f - t
                        current.add(PointF(u * u * curX + 2 * u * t * acx + t * t * ax, u * u * curY + 2 * u * t * acy + t * t * ay))
                    }
                    curX = ax; curY = ay
                }
                'C', 'c' -> {
                    val c1x = nextFloat() ?: break; val c1y = nextFloat() ?: break; val c2x = nextFloat() ?: break; val c2y = nextFloat() ?: break
                    val x = nextFloat() ?: break; val y = nextFloat() ?: break
                    val ac1x = if (cmd == 'c') curX + c1x else c1x; val ac1y = if (cmd == 'c') curY + c1y else c1y
                    val ac2x = if (cmd == 'c') curX + c2x else c2x; val ac2y = if (cmd == 'c') curY + c2y else c2y
                    val ax = if (cmd == 'c') curX + x else x; val ay = if (cmd == 'c') curY + y else y
                    for (s in 1..10) {
                        val t = s / 10f; val u = 1f - t
                        current.add(PointF(
                            u * u * u * curX + 3 * u * u * t * ac1x + 3 * u * t * t * ac2x + t * t * t * ax,
                            u * u * u * curY + 3 * u * u * t * ac1y + 3 * u * t * t * ac2y + t * t * t * ay
                        ))
                    }
                    curX = ax; curY = ay
                }
                else -> idx++
            }
        }
        if (current.size >= 2) strokes.add(current)
        return strokes
    }

    fun createSampleBouncingBall(): AnimationProject {
        val groundBox = NormalizedStroke(
            listOf(PointF(0.02f, 0.82f), PointF(0.98f, 0.82f), PointF(0.98f, 0.98f), PointF(0.02f, 0.98f), PointF(0.02f, 0.82f)),
            200L, StrokeLayer.BACKGROUND, ColorRole.OUTLINE
        )
        val groundFill = FillTarget(PointF(0.50f, 0.90f), StrokeLayer.BACKGROUND, ColorRole.GROUND_PROP)
        val frames = (0 until 24).map { index ->
            val phase = index / 23f
            val yCenter = 0.24f + 0.46f * (4f * phase * (1f - phase))
            val squash = if (index == 0 || index == 23) 1.0f else 1.0f - 0.16f * sin(phase * PI).toFloat()
            val rx = 0.08f / squash; val ry = 0.08f * squash
            val circlePts = (0..18).map { step ->
                val a = (2.0 * PI * step) / 18.0
                PointF((0.5f + rx * cos(a).toFloat()).coerceIn(0.03f, 0.97f), (yCenter + ry * sin(a).toFloat()).coerceIn(0.03f, 0.97f))
            }
            AnimationFrame(0, "Bouncing Ball (24fps)", listOf(groundBox), listOf(groundFill), listOf(NormalizedStroke(circlePts, 200L)), listOf(FillTarget(PointF(0.5f, yCenter), StrokeLayer.FOREGROUND, ColorRole.ACCENT)))
        }
        return AnimationProject("Sample Bouncing Ball (24f)", 24, frames)
    }
}

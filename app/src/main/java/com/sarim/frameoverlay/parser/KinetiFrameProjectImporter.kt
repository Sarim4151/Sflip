package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.core.document.AssetKind
import com.donnclab.kinetiframe.core.document.AudioClipPlacement
import com.donnclab.kinetiframe.core.document.Layer
import com.donnclab.kinetiframe.core.document.LayerType
import com.donnclab.kinetiframe.core.document.ProjectAsset
import com.donnclab.kinetiframe.core.document.ProjectDocument
import com.donnclab.kinetiframe.core.document.ProjectSaveDocument
import com.donnclab.kinetiframe.core.document.StageDimensions
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.sarim.frameoverlay.narration.Pcm16WavWriter
import com.sarim.frameoverlay.narration.NarrationSegmentFile
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import com.sarim.frameoverlay.service.FlipaClipLayerRouting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Imports Sflip's generated frame sequence as editable raster cels in a native KinetiFrame project.
 * Vector stroke semantics become raster pixels; frame order, FPS and the original Sflip project
 * remain untouched in Sflip. Frame pixels are streamed through a deliberately small disk-backed
 * LRU so importing a long sequence does not retain every full-resolution bitmap in RAM.
 */
object KinetiFrameProjectImporter {
    private const val MAX_IMPORT_FRAMES = 10_000
    private const val IMPORT_CACHE_BYTES = 24 * 1024 * 1024

    suspend fun importProject(
        context: Context,
        project: AnimationProject,
        narrationSegments: List<NarrationSegmentFile> = emptyList(),
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): String = withContext(Dispatchers.IO) {
        require(project.frames.isNotEmpty()) { "There are no frames to import." }
        require(project.frames.size <= MAX_IMPORT_FRAMES) {
            "This import contains ${project.frames.size} frames. Split it into smaller scene projects (maximum $MAX_IMPORT_FRAMES frames per import)."
        }
        // Validate the entire project and prepare its layer stack before creating any native
        // project. Invalid explicit layer indices must never be silently omitted on import.
        val layers = buildImportLayerStack(project)

        val app = context.applicationContext as? KinetiFrameApplication
            ?: error("The Animation Studio application container is unavailable.")
        val container = app.container
        val safeName = project.name.trim().take(48).ifBlank { "Sflip Animation" }
        val stage = StageDimensions.LandscapeHd
        val fps = project.fps.coerceIn(1, 30)
        val created = container.projectCatalog.create(name = safeName, stage = stage, fps = fps)
        val manifest = when (created) {
            is StoreResult.Value -> created.value
            is StoreResult.Failure -> throw IllegalStateException(created.message, created.cause)
        }

        try {
            val projectDirectory = container.projectOpener.projectDirectory(manifest.projectId)
            val narrationTracks = if (narrationSegments.isEmpty()) emptyList() else {
                createNarrationAudioTracks(narrationSegments, File(projectDirectory, "project-assets/audio"), fps)
            }
            val frameCache = FrameCacheManager(
                cacheDir = File(projectDirectory, "frames"),
                scope = this,
                maxRamBytes = IMPORT_CACHE_BYTES,
            )
            val width = stage.width
            val height = stage.height
            val layerIds = layers.map { it.id }
            val hasExplicitLayers = FlipaClipLayerRouting.hasExplicitLayerRouting(project.frames)

            project.frames.forEachIndexed { frameIndex, frame ->
                if (!hasExplicitLayers) {
                    val bitmap = withContext(Dispatchers.Default) {
                        renderFrame(frame, width, height)
                    }
                    // Preserve the original one-layer import path for older Sflip projects.
                    frameCache.putFrame("main", frameIndex, bitmap)
                } else {
                    // Keep the white drawing paper separate so every imported artwork layer
                    // remains independently editable and transparent outside its own pixels.
                    val paper = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    paper.eraseColor(android.graphics.Color.WHITE)
                    frameCache.putFrame("main", frameIndex, paper)

                    layers.drop(1).forEach { layer ->
                        val layerIndex = layer.id.removePrefix("sflip-layer-").toIntOrNull()
                            ?: error("Invalid imported Sflip layer identity: ${layer.id}")
                        val content = FlipaClipLayerRouting.contentForLayer(frame, layerIndex)
                        if (content.strokes.isNotEmpty() || content.fills.isNotEmpty()) {
                            val bitmap = withContext(Dispatchers.Default) {
                                renderLayer(frame, layerIndex, width, height)
                            }
                            frameCache.putFrame(layer.id, frameIndex, bitmap)
                        }
                    }
                }
                onProgress(frameIndex + 1, project.frames.size)
            }
            frameCache.persistAllToDisk(layerIds, project.frames.size)

            val saveDocument = ProjectSaveDocument(
                project = ProjectDocument(
                    id = manifest.projectId,
                    stage = stage,
                    fps = fps,
                    layers = layers,
                    assets = narrationTracks.associate { it.asset.id to it.asset },
                    audioClips = narrationTracks.associate { it.placement.clipId to it.placement },
                ),
                frameLayers = (0 until project.frames.size).associateWith { layers },
                totalFrames = maxOf(project.frames.size, narrationTracks.maxOfOrNull { it.placement.startFrame + it.placement.durationFrames } ?: 0),
            )
            val saved = container.projectSaver.save(
                projectId = manifest.projectId,
                document = saveDocument,
                draftFrames = null,
                time = System.currentTimeMillis(),
                frames = frameCache,
            )
            when (saved) {
                is StoreResult.Value -> manifest.projectId
                is StoreResult.Failure -> throw IllegalStateException(saved.message, saved.cause)
            }
        } catch (error: Throwable) {
            // Roll back only this newly-created incomplete project; never touch another project.
            container.projectCatalog.delete(manifest.projectId)
            throw error
        }
    }


    internal data class ImportedNarrationTrack(val asset: ProjectAsset, val placement: AudioClipPlacement, val copiedFile: File)

    /** Copies sentence/phrase WAVs and places each as an independent audio clip. */
    internal fun createNarrationAudioTracks(segments: List<NarrationSegmentFile>, audioDirectory: File, fps: Int): List<ImportedNarrationTrack> {
        require(fps in 1..60) { "Narration import requires a valid project FPS" }
        if (segments.isEmpty()) return emptyList()
        audioDirectory.mkdirs()
        var nextStartFrame = 0
        var sampleRate = 0
        return segments.mapIndexed { index, segment ->
            val metadata = Pcm16WavWriter.inspect(segment.file)
            if (sampleRate == 0) sampleRate = metadata.sampleRateHz
            require(metadata.sampleRateHz == sampleRate) { "Narration segments must share one sample rate" }
            val startFrame = nextStartFrame
            val durationFrames = samplesToFramesCeil(metadata.dataBytes.toLong() / 2L, fps, sampleRate).coerceAtLeast(1)
            nextStartFrame = Math.addExact(startFrame, durationFrames)
            val assetId = "audio-${java.util.UUID.randomUUID()}"
            val clipId = "audioclip-${java.util.UUID.randomUUID()}"
            val copiedFile = File(audioDirectory, "$assetId.wav")
            segment.file.copyTo(copiedFile, overwrite = false)
            val asset = ProjectAsset(id = assetId, kind = AssetKind.AUDIO, sourcePath = copiedFile.absolutePath, width = 0, height = 0)
            val label = segment.text.trim().replace(Regex("\\s+"), " ").take(36)
            val placement = AudioClipPlacement(clipId = clipId, assetId = assetId, trackIndex = 0, label = "Narration ${index + 1}: $label", startFrame = startFrame, durationFrames = durationFrames, waveformPeaks = Pcm16WavWriter.readWaveformPeaks(copiedFile), sourceDurationMicros = metadata.durationMicros)
            ImportedNarrationTrack(asset, placement, copiedFile)
        }
    }

    internal fun createNarrationAudioTrack(source: File, audioDirectory: File, fps: Int): ImportedNarrationTrack {
        val imported = createNarrationAudioTracks(listOf(NarrationSegmentFile("Narration", source)), audioDirectory, fps).single()
        return imported.copy(placement = imported.placement.copy(label = "Narration"))
    }

    private fun samplesToFramesCeil(samples: Long, fps: Int, sampleRate: Int): Int {
        val numerator = Math.multiplyExact(samples, fps.toLong())
        val frames = numerator / sampleRate.toLong() + if (numerator % sampleRate.toLong() == 0L) 0L else 1L
        require(frames <= Int.MAX_VALUE) { "Narration exceeds supported timeline length" }
        return frames.toInt()
    }
    /**
     * Produces a KinetiFrame stack that preserves explicit Sflip layer indices. The legacy
     * import format intentionally remains a single editable Main Layer for compatibility.
     */
    internal fun buildImportLayerStack(project: AnimationProject): List<Layer> {
        AnimationProjectQualityGate.requireValid(project)
        if (!FlipaClipLayerRouting.hasExplicitLayerRouting(project.frames)) {
            return listOf(
                Layer(
                    name = "Main Layer",
                    id = "main",
                    populatedFrames = project.frames.indices.toSet(),
                ),
            )
        }

        val paper = Layer(
            name = "Paper",
            id = "main",
            type = LayerType.BACKGROUND,
            zIndex = 0,
            populatedFrames = project.frames.indices.toSet(),
        )
        val requiredCount = FlipaClipLayerRouting.requiredLayerCount(project.frames)
        val artworkLayers = (1..requiredCount).mapNotNull { layerIndex ->
            val populatedFrames = project.frames.mapIndexedNotNull { frameIndex, frame ->
                val content = FlipaClipLayerRouting.contentForLayer(frame, layerIndex)
                frameIndex.takeIf { content.strokes.isNotEmpty() || content.fills.isNotEmpty() }
            }.toSet()
            if (populatedFrames.isEmpty()) {
                null
            } else {
                Layer(
                    name = when (layerIndex) {
                        1 -> "Background"
                        2 -> "Midground / Props"
                        3 -> "Character"
                        4 -> "Foreground"
                        5 -> "Effects"
                        else -> "Layer $layerIndex"
                    },
                    id = "sflip-layer-$layerIndex",
                    type = LayerType.RASTER,
                    zIndex = layerIndex,
                    populatedFrames = populatedFrames,
                )
            }
        }
        return listOf(paper) + artworkLayers
    }

    /** Renders only the artwork assigned to one explicit Sflip layer onto transparency. */
    internal fun renderLayer(
        frame: AnimationFrame,
        layerIndex: Int,
        width: Int,
        height: Int,
    ): Bitmap {
        require(layerIndex in 1..128) { "Sflip layer index must be between 1 and 128." }
        val content = FlipaClipLayerRouting.contentForLayer(frame, layerIndex)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
        drawFills(bitmap, width, height, content.strokes, content.fills, StrokeLayer.BACKGROUND)
        drawFills(bitmap, width, height, content.strokes, content.fills, StrokeLayer.FOREGROUND)
        drawStrokes(bitmap, width, height, content.strokes)
        return bitmap
    }

    internal fun renderFrame(frame: AnimationFrame, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        drawFills(bitmap, width, height, frame.backgroundStrokes, frame.backgroundFills, StrokeLayer.BACKGROUND)
        drawFills(bitmap, width, height, frame.foregroundStrokes, frame.foregroundFills, StrokeLayer.FOREGROUND)
        drawStrokes(bitmap, width, height, frame.backgroundStrokes)
        drawStrokes(bitmap, width, height, frame.foregroundStrokes)
        return bitmap
    }

    /** Deterministic even-odd scanline fill; avoids platform Canvas clip/path fill differences. */
    private fun drawFills(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        strokes: List<NormalizedStroke>,
        fills: List<FillTarget>,
        layer: StrokeLayer,
    ) {
        val candidates = strokes.filter { it.layer == layer && it.points.size >= 4 }
        fills.filter { it.layer == layer }.forEach { fill ->
            val match = candidates.firstOrNull { stroke ->
                containsPoint(stroke.points, fill.point)
            } ?: return@forEach
            val points = match.points
            val minY = floor(points.minOf { it.y }.coerceIn(0f, 1f) * height).toInt().coerceIn(0, height - 1)
            val maxY = ceil(points.maxOf { it.y }.coerceIn(0f, 1f) * height).toInt().coerceIn(0, height - 1)
            val color = colorFor(fill.colorRole)
            val row = IntArray(width)
            val intersections = ArrayList<Float>(points.size)

            for (y in minY..maxY) {
                val scanY = (y + 0.5f) / height
                intersections.clear()
                var previous = points.last()
                for (current in points) {
                    if ((current.y <= scanY && previous.y > scanY) ||
                        (previous.y <= scanY && current.y > scanY)
                    ) {
                        val x = current.x + (scanY - current.y) *
                            (previous.x - current.x) / (previous.y - current.y)
                        intersections.add(x.coerceIn(0f, 1f) * width)
                    }
                    previous = current
                }
                if (intersections.size < 2) continue
                intersections.sort()
                bitmap.getPixels(row, 0, width, 0, y, width, 1)
                var i = 0
                while (i + 1 < intersections.size) {
                    val left = ceil(intersections[i] - 0.5f).toInt().coerceIn(0, width - 1)
                    val right = floor(intersections[i + 1] - 0.5f).toInt().coerceIn(0, width - 1)
                    if (right >= left) {
                        for (x in left..right) row[x] = color
                    }
                    i += 2
                }
                bitmap.setPixels(row, 0, width, 0, y, width, 1)
            }
        }
    }

    /** Ray-casting against the original normalised path; avoids Region's raster edge ambiguity. */
    internal fun containsPoint(points: List<PointF>, point: PointF): Boolean {
        if (points.size < 4) return false
        val x = point.x.coerceIn(0f, 1f)
        val y = point.y.coerceIn(0f, 1f)
        var inside = false
        var previous = points.last()
        for (current in points) {
            val crosses = (current.y > y) != (previous.y > y)
            if (crosses) {
                val crossingX = (previous.x - current.x) * (y - current.y) /
                    (previous.y - current.y) + current.x
                if (x < crossingX) inside = !inside
            }
            previous = current
        }
        return inside
    }

    private fun drawStrokes(bitmap: Bitmap, width: Int, height: Int, strokes: List<NormalizedStroke>) {
        strokes.forEach { stroke ->
            if (stroke.points.size < 2) return@forEach
            val radius = (width * 0.0025f).coerceAtLeast(2.5f) / 2f
            val color = colorFor(stroke.colorRole)
            val points = stroke.points.map {
                PointF(it.x.coerceIn(0f, 1f) * (width - 1), it.y.coerceIn(0f, 1f) * (height - 1))
            }
            for (segment in 0 until points.lastIndex) {
                val a = points[segment]
                val b = points[segment + 1]
                val dx = b.x - a.x
                val dy = b.y - a.y
                val steps = ceil(kotlin.math.max(kotlin.math.abs(dx), kotlin.math.abs(dy)) * 2f).toInt().coerceAtLeast(1)
                for (step in 0..steps) {
                    val t = step.toFloat() / steps
                    val px = a.x + dx * t
                    val py = a.y + dy * t
                    val cx = px.toInt()
                    val cy = py.toInt()
                    val r = ceil(radius).toInt()
                    for (y in (cy - r).coerceAtLeast(0)..(cy + r).coerceAtMost(height - 1)) {
                        for (x in (cx - r).coerceAtLeast(0)..(cx + r).coerceAtMost(width - 1)) {
                            val ox = x - px
                            val oy = y - py
                            if (ox * ox + oy * oy <= radius * radius) bitmap.setPixel(x, y, color)
                        }
                    }
                }
            }
        }
    }

    internal fun polygonPath(points: List<PointF>, width: Int, height: Int): Path? {
        if (points.size < 4) return null
        val first = points.first()
        val last = points.last()
        if (kotlin.math.abs(first.x - last.x) > 0.035f || kotlin.math.abs(first.y - last.y) > 0.035f) return null
        return Path().apply {
            points.forEachIndexed { index, point ->
                val x = point.x.coerceIn(0f, 1f) * width
                val y = point.y.coerceIn(0f, 1f) * height
                if (index == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }

    private fun colorFor(role: ColorRole): Int = when (role) {
        ColorRole.OUTLINE -> android.graphics.Color.rgb(31, 34, 43)
        ColorRole.SKY_BG -> android.graphics.Color.rgb(151, 207, 239)
        ColorRole.GROUND_PROP -> android.graphics.Color.rgb(117, 169, 116)
        ColorRole.CHARACTER, ColorRole.SKIN -> android.graphics.Color.rgb(245, 202, 158)
        ColorRole.ACCENT -> android.graphics.Color.rgb(242, 145, 83)
        ColorRole.HAIR -> android.graphics.Color.rgb(69, 48, 43)
        ColorRole.FABRIC -> android.graphics.Color.rgb(75, 112, 151)
        ColorRole.SHADOW -> android.graphics.Color.rgb(77, 72, 93)
        ColorRole.HIGHLIGHT -> android.graphics.Color.rgb(255, 231, 170)
        ColorRole.WOOD -> android.graphics.Color.rgb(139, 90, 58)
        ColorRole.METAL -> android.graphics.Color.rgb(156, 165, 176)
        ColorRole.WATER -> android.graphics.Color.rgb(70, 144, 194)
        ColorRole.FOLIAGE -> android.graphics.Color.rgb(84, 145, 78)
        ColorRole.STONE -> android.graphics.Color.rgb(130, 132, 137)
    }
}

package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.core.document.Layer
import com.donnclab.kinetiframe.core.document.ProjectDocument
import com.donnclab.kinetiframe.core.document.ProjectSaveDocument
import com.donnclab.kinetiframe.core.document.StageDimensions
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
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
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): String = withContext(Dispatchers.IO) {
        require(project.frames.isNotEmpty()) { "There are no frames to import." }
        require(project.frames.size <= MAX_IMPORT_FRAMES) {
            "This import contains ${project.frames.size} frames. Split it into smaller scene projects (maximum $MAX_IMPORT_FRAMES frames per import)."
        }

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
            val frameCache = FrameCacheManager(
                cacheDir = File(projectDirectory, "frames"),
                scope = this,
                maxRamBytes = IMPORT_CACHE_BYTES,
            )
            val width = stage.width
            val height = stage.height

            project.frames.forEachIndexed { index, frame ->
                val bitmap = withContext(Dispatchers.Default) {
                    renderFrame(frame, width, height)
                }
                // Ownership transfers to FrameCacheManager; it persists evicted cels to disk.
                frameCache.putFrame("main", index, bitmap)
                onProgress(index + 1, project.frames.size)
            }
            frameCache.persistAllToDisk(listOf("main"), project.frames.size)

            val mainLayer = Layer(
                name = "Main Layer",
                id = "main",
                populatedFrames = (0 until project.frames.size).toSet(),
            )
            val saveDocument = ProjectSaveDocument(
                project = ProjectDocument(
                    id = manifest.projectId,
                    stage = stage,
                    fps = fps,
                    layers = listOf(mainLayer),
                ),
                frameLayers = (0 until project.frames.size).associateWith { listOf(mainLayer) },
                totalFrames = project.frames.size,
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
        ColorRole.CHARACTER -> android.graphics.Color.rgb(245, 202, 158)
        ColorRole.ACCENT -> android.graphics.Color.rgb(242, 145, 83)
    }
}

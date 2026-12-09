package com.sarim.frameoverlay.parser

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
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
import com.donnclab.kinetiframe.media.audio.WaveformExtractor
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.sarim.frameoverlay.parser.AudioTrackImport
import com.sarim.frameoverlay.parser.AudioTrackKind
import com.sarim.frameoverlay.model.AnimationFrame
import com.sarim.frameoverlay.generation.SflipStyle
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.StrokeLayer
import com.sarim.frameoverlay.SflipDiagnostics
import com.sarim.frameoverlay.model.AnimationLayerRouting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
    /** Matches KinetiFrame's native CelExposureIndex ceiling for linked exposure holds. */
    internal const val MAX_HOLD_EXPOSURE_FRAMES = 1_000
    private const val IMPORT_CACHE_BYTES = 24 * 1024 * 1024

    /** Contiguous inclusive frame run `[startFrame..endFrameInclusive]` sharing identical raster content. */
    internal data class CelExposureRun(
        val startFrame: Int,
        val endFrameInclusive: Int,
    ) {
        val heldTailCount: Int get() = (endFrameInclusive - startFrame).coerceAtLeast(0)
    }

    /** Groups a sequence of populated frame indices into contiguous identical runs for native exposure holds. */
    internal fun computeIdenticalRuns(
        populatedFrames: List<Int>,
        sameAs: (prevFrame: Int, curFrame: Int) -> Boolean,
    ): List<CelExposureRun> {
        if (populatedFrames.isEmpty()) return emptyList()
        val runs = ArrayList<CelExposureRun>()
        var runStart = populatedFrames.first()
        var prev = runStart
        for (i in 1 until populatedFrames.size) {
            val cur = populatedFrames[i]
            if (cur == prev + 1 && sameAs(prev, cur)) {
                prev = cur
            } else {
                runs += CelExposureRun(runStart, prev)
                runStart = cur
                prev = cur
            }
        }
        runs += CelExposureRun(runStart, prev)
        return runs
    }

    suspend fun importProject(
        context: Context,
        project: AnimationProject,
        audioImports: List<AudioTrackImport> = emptyList(),
        stage: StageDimensions = StageDimensions.LandscapeHd,
        paintedBackdrops: Map<Int, Bitmap> = emptyMap(),
        paintFrame: (suspend (guide: Bitmap, frameIndex: Int) -> Bitmap)? = null,
        style: SflipStyle = SflipStyle.CINEMATIC_GOUACHE,
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): String = withContext(Dispatchers.IO) {
        activeStyle = style
        try {
            importProjectInStyle(context, project, audioImports, stage, paintedBackdrops, paintFrame, onProgress)
        } finally {
            activeStyle = SflipStyle.CINEMATIC_GOUACHE
        }
    }

    private suspend fun importProjectInStyle(
        context: Context,
        project: AnimationProject,
        audioImports: List<AudioTrackImport>,
        stage: StageDimensions,
        paintedBackdrops: Map<Int, Bitmap>,
        paintFrame: (suspend (guide: Bitmap, frameIndex: Int) -> Bitmap)?,
        onProgress: (completed: Int, total: Int) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val importStartedAt = SystemClock.elapsedRealtime()
        require(project.frames.isNotEmpty()) { "There are no frames to import." }
        require(project.frames.size <= MAX_IMPORT_FRAMES) {
            "This import contains ${project.frames.size} frames. Split it into smaller scene projects (maximum $MAX_IMPORT_FRAMES frames per import)."
        }
        // Validate the entire project and prepare its layer stack before creating any native
        // project. Invalid explicit layer indices must never be silently omitted on import.
        require(paintFrame == null || project.frames.size <= MAX_HOLD_EXPOSURE_FRAMES) { "Frame-by-frame painting supports at most $MAX_HOLD_EXPOSURE_FRAMES frames." }
        // Frame-by-frame painting: every drawn frame becomes one painted cel on a single layer, like hand-drawn animation.
        val layers = if (paintFrame != null) {
            AnimationProjectQualityGate.requireValid(project)
            listOf(Layer(name = "Painted frames", id = "main", populatedFrames = project.frames.indices.toSet()))
        } else {
            buildImportLayerStack(project)
        }
        val backdropLayerIds = if (paintFrame == null && paintedBackdrops.isNotEmpty()) backdropLayerIds(layers, project.frames.size, paintedBackdrops.keys) else emptySet()

        val app = context.applicationContext as? KinetiFrameApplication
            ?: error("The Animation Studio application container is unavailable.")
        val container = app.container
        val safeName = project.name.trim().take(48).ifBlank { "Sflip Animation" }
        val fps = project.fps.coerceIn(1, 30)
        val created = container.projectCatalog.create(name = safeName, stage = stage, fps = fps)
        val manifest = when (created) {
            is StoreResult.Value -> created.value
            is StoreResult.Failure -> throw IllegalStateException(created.message, created.cause)
        }

        try {
            val projectDirectory = container.projectOpener.projectDirectory(manifest.projectId)
            val importedAudioTracks = importAudioTracks(context, audioImports, File(projectDirectory, "project-assets/audio"), fps)
            writeAudioImportManifest(File(projectDirectory, "audio-import-manifest.json"), importedAudioTracks)
            val frameCache = FrameCacheManager(
                cacheDir = File(projectDirectory, "frames"),
                scope = this,
                maxRamBytes = IMPORT_CACHE_BYTES,
            )
            val width = stage.width
            val height = stage.height
            val layerIds = layers.map { it.id }
            val hasExplicitLayers = AnimationLayerRouting.hasExplicitLayerRouting(project.frames)

            val totalFrameCount = project.frames.size
            val resolvedTotalFrames = maxOf(
                totalFrameCount,
                importedAudioTracks.maxOfOrNull { it.placement.startFrame + it.placement.durationFrames } ?: 0,
            )
            val useNativeExposureHolds = hasExplicitLayers && resolvedTotalFrames <= MAX_HOLD_EXPOSURE_FRAMES
            require(paintedBackdrops.isEmpty() || paintFrame != null || useNativeExposureHolds) { "Painted backdrop needs a layered project of at most $MAX_HOLD_EXPOSURE_FRAMES frames (audio included)." }
            val lastContentByLayer = HashMap<String, AnimationLayerRouting.LayerContent>()
            val lastBitmapByLayer = HashMap<String, Bitmap>()
            var renderedCelCount = 0
            var reusedStaticCelCount = 0
            var heldExposureFrames = 0
            val celQueueStartedAt = SystemClock.elapsedRealtime()
            try {
                if (paintFrame != null) {
                    val guideW = 768
                    val guideH = (guideW * height / width) / 8 * 8
                    // With painted backdrops, each scene's background is painted once and only the characters are repainted per frame.
                    val scenes = backgroundRanges(project).filter { it.first in paintedBackdrops }
                    val fitted = scenes.associate { (index, _) -> index to coverCrop(paintedBackdrops.getValue(index), guideW, guideH) }
                    val layerCount = AnimationLayerRouting.requiredLayerCount(project.frames)
                    // Last finished frame of this scene: still characters keep its paint, only moving ones take new paint.
                    var prev: Bitmap? = null
                    var prevFrame: AnimationFrame? = null
                    var prevBg: Int? = null
                    var flickerFrames = 0
                    var worstJump = 0f
                    computeIdenticalRuns(project.frames.indices.toList()) { a, b -> project.frames[a] == project.frames[b] && project.fades[a] == project.fades[b] }.forEach { run ->
                        val frame = project.frames[run.startFrame]
                        val bgIndex = scenes.firstOrNull { run.startFrame in it.second }?.first
                        val backdrop = bgIndex?.let { fitted.getValue(it) }
                        val overlay = backdrop?.let {
                            withContext(Dispatchers.Default) { characterOverlay(frame, bgIndex!!, layerCount, guideW, guideH) }
                        }
                        val guide = withContext(Dispatchers.Default) {
                            if (backdrop != null && overlay != null) {
                                backdrop.copy(Bitmap.Config.ARGB_8888, true).also { Canvas(it).drawBitmap(overlay, 0f, 0f, null) }
                            } else {
                                renderFrame(frame, guideW, guideH)
                            }
                        }
                        val painted = paintFrame(guide, run.startFrame)
                        guide.recycle()
                        val finished = if (backdrop != null && overlay != null) {
                            withContext(Dispatchers.Default) {
                                val fitted = coverCrop(painted, guideW, guideH)
                                val last = prev
                                val lastFrame = prevFrame
                                if (last == null || lastFrame == null || prevBg != bgIndex) {
                                    keepPaintNearCharacters(backdrop, fitted, overlay)
                                } else {
                                    val (moving, still) = (1..layerCount).filter { it != bgIndex }.partition {
                                        AnimationLayerRouting.contentForLayer(frame, it) != AnimationLayerRouting.contentForLayer(lastFrame, it)
                                    }
                                    val now = layersOverlay(frame, moving, guideW, guideH)
                                    val before = layersOverlay(lastFrame, moving, guideW, guideH)
                                    val kept = layersOverlay(frame, still, guideW, guideH)
                                    repaintMovingOnly(last, backdrop, fitted, now, before, kept).also { now.recycle(); before.recycle(); kept.recycle() }
                                }.also { fitted.recycle() }
                            }
                        } else {
                            painted
                        }
                        overlay?.recycle()
                        // Flicker check: a frame in the same scene whose whole picture jumps (not just the characters) is flagged.
                        prev?.takeIf { prevBg == bgIndex && !finished.isRecycled && it.width == finished.width && it.height == finished.height }?.let {
                            val jump = meanPixelDifference(it, finished)
                            worstJump = maxOf(worstJump, jump)
                            if (jump > FLICKER_JUMP) flickerFrames++
                        }
                        frameCache.putFrame("main", run.startFrame, finishPainted(finished, project.fades[run.startFrame]).let { done -> coverCrop(done, width, height).also { done.recycle() } })
                        prev?.recycle()
                        prev = finished.takeIf { it !== painted }
                        prevFrame = frame
                        prevBg = bgIndex
                        painted.recycle()
                        renderedCelCount++
                        if (run.endFrameInclusive > run.startFrame) {
                            frameCache.holdDrawing(layerId = "main", first = run.startFrame, last = run.endFrameInclusive, totalFrames = totalFrameCount, sourceFrame = run.startFrame)
                            heldExposureFrames += run.heldTailCount
                        }
                        onProgress(run.endFrameInclusive + 1, totalFrameCount)
                    }
                    prev?.recycle()
                    SflipDiagnostics.log("importer", "painted_flicker_check", mapOf("flickerFrames" to flickerFrames, "worstMeanJump" to worstJump))
                } else if (!hasExplicitLayers) {
                    project.frames.forEachIndexed { frameIndex, frame ->
                        val bitmap = withContext(Dispatchers.Default) {
                            renderFrame(frame, width, height)
                        }
                        renderedCelCount++
                        // Preserve the original one-layer import path for older Sflip projects.
                        frameCache.putFrame("main", frameIndex, bitmap)
                        onProgress(frameIndex + 1, totalFrameCount)
                    }
                } else if (useNativeExposureHolds) {
                    // Single white Paper cel held across the entire timeline via KinetiFrame's native exposure index.
                    val paper = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    paper.eraseColor(android.graphics.Color.WHITE)
                    frameCache.putFrame("main", 0, paper)
                    renderedCelCount++
                    if (totalFrameCount > 1) {
                        frameCache.holdDrawing(
                            layerId = "main",
                            first = 0,
                            last = totalFrameCount - 1,
                            totalFrames = totalFrameCount,
                            sourceFrame = 0,
                        )
                        heldExposureFrames += totalFrameCount - 1
                    }

                    val artLayers = layers.drop(1).filter { it.id != FADE_LAYER_ID }
                    val totalSteps = (artLayers.sumOf { it.populatedFrames.size }).coerceAtLeast(1)
                    var completedSteps = 0
                    artLayers.forEach { layer ->
                        val paintedBackdrop = layer.id.takeIf { it in backdropLayerIds }?.let { paintedBackdrops[it.removePrefix("sflip-layer-").toInt()] }
                        if (paintedBackdrop != null) {
                            // The painted backdrop replaces the shape-drawn sky/ground cel; it stays an editable raster layer.
                            val first = layer.populatedFrames.min()
                            val last = layer.populatedFrames.max()
                            frameCache.putFrame(layer.id, first, coverCrop(paintedBackdrop, width, height))
                            renderedCelCount++
                            if (last > first) {
                                frameCache.holdDrawing(layerId = layer.id, first = first, last = last, totalFrames = totalFrameCount, sourceFrame = first)
                                heldExposureFrames += last - first
                            }
                            completedSteps += layer.populatedFrames.size
                            return@forEach
                        }
                        val layerIndex = layer.id.removePrefix("sflip-layer-").toIntOrNull()
                            ?: error("Invalid imported Sflip layer identity: ${layer.id}")
                        val contentByFrame = HashMap<Int, AnimationLayerRouting.LayerContent>(totalFrameCount)
                        val populated = ArrayList<Int>(totalFrameCount)
                        project.frames.forEachIndexed { frameIndex, frame ->
                            val content = AnimationLayerRouting.contentForLayer(frame, layerIndex)
                            if (content.strokes.isNotEmpty() || content.fills.isNotEmpty()) {
                                contentByFrame[frameIndex] = content
                                populated += frameIndex
                            }
                        }
                        val runs = computeIdenticalRuns(populated) { prev, cur ->
                            sameLayerContent(contentByFrame.getValue(prev), contentByFrame.getValue(cur))
                        }
                        // Bounded parallel cel rasterization (max 3 full-HD bitmaps in flight to protect 6 GB RAM).
                        runs.chunked(3).forEach { batch ->
                            val renderedBatch = coroutineScope {
                                batch.map { run ->
                                    async(Dispatchers.Default) {
                                        run to renderLayerContent(contentByFrame.getValue(run.startFrame), width, height)
                                    }
                                }.awaitAll()
                            }
                            renderedBatch.forEach { (run, freshlyRendered) ->
                                renderedCelCount++
                                frameCache.putFrame(layer.id, run.startFrame, freshlyRendered)
                                if (run.endFrameInclusive > run.startFrame) {
                                    frameCache.holdDrawing(
                                        layerId = layer.id,
                                        first = run.startFrame,
                                        last = run.endFrameInclusive,
                                        totalFrames = totalFrameCount,
                                        sourceFrame = run.startFrame,
                                    )
                                    heldExposureFrames += run.heldTailCount
                                }
                                completedSteps += (run.endFrameInclusive - run.startFrame + 1)
                                val scaledProgress = ((completedSteps.toLong() * totalFrameCount) / totalSteps).toInt().coerceIn(1, totalFrameCount)
                                onProgress(scaledProgress, totalFrameCount)
                            }
                        }
                    }
                    onProgress(totalFrameCount, totalFrameCount)
                } else {
                    // > 1,000 frame fallback (outside CelExposureIndex ceiling): only clone a bitmap when the
                    // immediately following frame actually shares identical content (zero wasted copy on moving frames).
                    project.frames.forEachIndexed { frameIndex, frame ->
                        val paper = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        paper.eraseColor(android.graphics.Color.WHITE)
                        frameCache.putFrame("main", frameIndex, paper)

                        layers.drop(1).filter { it.id != FADE_LAYER_ID }.forEach { layer ->
                            val layerIndex = layer.id.removePrefix("sflip-layer-").toIntOrNull()
                                ?: error("Invalid imported Sflip layer identity: ${layer.id}")
                            val content = AnimationLayerRouting.contentForLayer(frame, layerIndex)
                            if (content.strokes.isNotEmpty() || content.fills.isNotEmpty()) {
                                val nextMatches = if (frameIndex + 1 < totalFrameCount) {
                                    val nextContent = AnimationLayerRouting.contentForLayer(project.frames[frameIndex + 1], layerIndex)
                                    sameLayerContent(content, nextContent)
                                } else {
                                    false
                                }
                                val prevContent = lastContentByLayer[layer.id]
                                val prevBitmap = lastBitmapByLayer[layer.id]
                                val bitmap = if (prevContent != null && prevBitmap != null &&
                                    !prevBitmap.isRecycled && sameLayerContent(prevContent, content)
                                ) {
                                    reusedStaticCelCount++
                                    if (nextMatches) {
                                        prevBitmap.copy(Bitmap.Config.ARGB_8888, true)
                                    } else {
                                        lastBitmapByLayer.remove(layer.id)
                                        lastContentByLayer.remove(layer.id)
                                        prevBitmap
                                    }
                                } else {
                                    renderedCelCount++
                                    val freshlyRendered = withContext(Dispatchers.Default) {
                                        renderLayerContent(content, width, height)
                                    }
                                    prevBitmap?.takeIf { !it.isRecycled }?.recycle()
                                    if (nextMatches) {
                                        lastContentByLayer[layer.id] = content
                                        lastBitmapByLayer[layer.id] = freshlyRendered.copy(Bitmap.Config.ARGB_8888, true)
                                    } else {
                                        lastContentByLayer.remove(layer.id)
                                        lastBitmapByLayer.remove(layer.id)
                                    }
                                    freshlyRendered
                                }
                                frameCache.putFrame(layer.id, frameIndex, bitmap)
                            }
                        }
                        onProgress(frameIndex + 1, totalFrameCount)
                    }
                }
            } finally {
                lastBitmapByLayer.values.forEach { cached ->
                    if (!cached.isRecycled) cached.recycle()
                }
                lastBitmapByLayer.clear()
                lastContentByLayer.clear()
            }
            val celQueueElapsedMs = SystemClock.elapsedRealtime() - celQueueStartedAt
            val cachePersistStartedAt = SystemClock.elapsedRealtime()
            frameCache.persistAllToDisk(layerIds, totalFrameCount)
            val cachePersistElapsedMs = SystemClock.elapsedRealtime() - cachePersistStartedAt
            val nativeLinkedCels = if (useNativeExposureHolds) frameCache.exposures() else null
            SflipDiagnostics.log(
                "importer",
                "frame_cache_persisted",
                mapOf(
                    "celQueueMs" to celQueueElapsedMs,
                    "cachePersistMs" to cachePersistElapsedMs,
                    "totalElapsedMs" to (SystemClock.elapsedRealtime() - importStartedAt),
                    "nativeExposureHolds" to useNativeExposureHolds,
                    "heldExposureFrames" to heldExposureFrames,
                ),
            )
            if (paintFrame == null && project.fades.isNotEmpty() && hasExplicitLayers) {
                project.fades.forEach { (frameIndex, alpha) ->
                    val black = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    black.eraseColor(android.graphics.Color.argb((alpha.coerceIn(0f, 1f) * 255).toInt(), 0, 0, 0))
                    frameCache.putFrame(FADE_LAYER_ID, frameIndex, black)
                }
            }
            SflipDiagnostics.log(
                "importer",
                "cels_rasterized",
                mapOf(
                    "frames" to totalFrameCount,
                    "layers" to layers.size,
                    "fps" to fps,
                    "stageWidth" to width,
                    "stageHeight" to height,
                    "renderedCels" to renderedCelCount,
                    "copiedHoldCels" to reusedStaticCelCount,
                    "heldExposureFrames" to heldExposureFrames,
                ),
            )

            val projectDocument = ProjectDocument(
                id = manifest.projectId,
                stage = stage,
                fps = fps,
                layers = layers,
                assets = importedAudioTracks.associate { it.asset.id to it.asset },
                audioClips = importedAudioTracks.associate { it.placement.clipId to it.placement },
            )
            val frameLayerMap = (0 until totalFrameCount).associateWith { layers }
            val saveDocument = if (nativeLinkedCels != null) {
                ProjectSaveDocument(
                    project = projectDocument,
                    frameLayers = frameLayerMap,
                    totalFrames = resolvedTotalFrames,
                    linkedCels = nativeLinkedCels,
                )
            } else {
                ProjectSaveDocument(
                    project = projectDocument,
                    frameLayers = frameLayerMap,
                    totalFrames = resolvedTotalFrames,
                )
            }
            val saved = container.projectSaver.save(
                projectId = manifest.projectId,
                document = saveDocument,
                draftFrames = null,
                time = System.currentTimeMillis(),
                frames = frameCache,
            )
            val savedProjectId = when (saved) {
                is StoreResult.Value -> manifest.projectId
                is StoreResult.Failure -> throw IllegalStateException(saved.message, saved.cause)
            }
            SflipDiagnostics.log(
                "importer",
                "project_saved",
                mapOf("projectSaveElapsedMs" to (SystemClock.elapsedRealtime() - cachePersistStartedAt - cachePersistElapsedMs), "totalElapsedMs" to (SystemClock.elapsedRealtime() - importStartedAt)),
            )
            savedProjectId
        } catch (error: Throwable) {
            // Roll back only this newly-created incomplete project; never touch another project.
            container.projectCatalog.delete(manifest.projectId)
            throw error
        }
    }


    internal data class ImportedAudioTrack(
        val asset: ProjectAsset,
        val placement: AudioClipPlacement,
        val copiedFile: File,
        val import: AudioTrackImport,
        val durationMillis: Long
    )

    /**
     * Imports user-selected music/effects without decoding or re-encoding the source.
     * KinetiFrame's audio engine owns playback and its six editable timeline lanes.
     */
    private fun importAudioTracks(
        context: Context,
        imports: List<AudioTrackImport>,
        audioDirectory: File,
        fps: Int
    ): List<ImportedAudioTrack> {
        if (imports.isEmpty()) return emptyList()
        require(fps in 1..60) { "Audio import requires a valid project FPS" }
        audioDirectory.mkdirs()
        return imports.map { audioImport ->
            val uri = Uri.parse(audioImport.uri)
            val durationMillis = readAudioDurationMillis(context, uri)
            val assetId = "audio-${java.util.UUID.randomUUID()}"
            val clipId = "audioclip-${java.util.UUID.randomUUID()}"
            val extension = audioImport.displayName.substringAfterLast('.', "m4a")
                .lowercase().filter { it.isLetterOrDigit() }.take(8).ifBlank { "audio" }
            val copiedFile = File(audioDirectory, "$assetId.$extension")
            val input = context.contentResolver.openInputStream(uri)
                ?: error("Could not open audio file: ${audioImport.displayName}")
            input.use { source -> copiedFile.outputStream().use { target -> source.copyTo(target) } }
            require(copiedFile.isFile && copiedFile.length() > 0L) {
                "Audio file was empty or could not be copied: ${audioImport.displayName}"
            }
            val asset = ProjectAsset(
                id = assetId,
                kind = AssetKind.AUDIO,
                sourcePath = copiedFile.absolutePath,
                width = 0,
                height = 0
            )
            val waveform = WaveformExtractor.fromFile(
                sourcePath = copiedFile.absolutePath,
                durationMicros = Math.multiplyExact(durationMillis, 1_000L)
            )
            val placement = createAudioClipPlacement(
                audioImport = audioImport,
                assetId = assetId,
                clipId = clipId,
                durationMillis = durationMillis,
                fps = fps,
                waveformPeaks = waveform.peaks
            )
            ImportedAudioTrack(asset, placement, copiedFile, audioImport, durationMillis)
        }
    }

    /**
     * Keeps audio origin and rights beside the project so imported tracks never lose provenance.
     * The original content URI is intentionally not persisted because it may expose private paths
     * or stop resolving after the Android document grant expires.
     */
    private fun writeAudioImportManifest(file: File, tracks: List<ImportedAudioTrack>) {
        if (tracks.isEmpty()) return
        val root = org.json.JSONObject()
            .put("schemaVersion", 1)
            .put("audioAssets", org.json.JSONArray().apply {
                tracks.forEach { track ->
                    put(
                        org.json.JSONObject()
                            .put("assetId", track.asset.id)
                            .put("fileName", track.copiedFile.name)
                            .put("kind", track.import.kind.name)
                            .put("trackIndex", track.placement.trackIndex)
                            .put("trackNumber", track.placement.trackIndex + 1)
                            .put("startFrame", track.placement.startFrame)
                            .put("durationMillis", track.durationMillis)
                            .put("durationFrames", track.placement.durationFrames)
                            .put("waveformPeakCount", track.placement.waveformPeaks.size)
                            .put("sha256", sha256(track.copiedFile))
                            .put("source", track.import.source.trim())
                            .put("license", track.import.license.trim())
                            .put("attribution", track.import.attribution.trim())
                    )
                }
            })
        file.parentFile?.mkdirs()
        file.writeText(root.toString(2), Charsets.UTF_8)
    }

    private fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        java.io.FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun readAudioDurationMillis(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            require(duration != null && duration > 0L) {
                "Android could not read a valid duration for this audio file."
            }
            duration
        } finally {
            retriever.release()
        }
    }

    internal fun createAudioClipPlacement(
        audioImport: AudioTrackImport,
        assetId: String,
        clipId: String,
        durationMillis: Long,
        fps: Int,
        waveformPeaks: List<Float> = emptyList()
    ): AudioClipPlacement {
        require(assetId.isNotBlank() && clipId.isNotBlank())
        require(durationMillis > 0L) { "Audio duration must be positive" }
        require(fps in 1..60) { "Audio import requires a valid project FPS" }
        val numerator = Math.multiplyExact(durationMillis, fps.toLong())
        val durationFramesLong = Math.addExact(numerator, 999L) / 1_000L
        require(durationFramesLong in 1..Int.MAX_VALUE.toLong()) { "Audio duration exceeds supported timeline length" }
        val prefix = when (audioImport.kind) {
            AudioTrackKind.BACKGROUND_MUSIC -> "Background Music"
            AudioTrackKind.SOUND_EFFECT -> "Sound Effect"
        }
        return AudioClipPlacement(
            clipId = clipId,
            assetId = assetId,
            trackIndex = audioImport.trackIndex,
            label = "$prefix: ${audioImport.displayName.take(64)}",
            startFrame = audioImport.startFrame,
            durationFrames = durationFramesLong.toInt(),
            waveformPeaks = waveformPeaks,
            sourceDurationMicros = Math.multiplyExact(durationMillis, 1_000L)
        )
    }
    /**
     * Produces a KinetiFrame stack that preserves explicit Sflip layer indices. The legacy
     * import format intentionally remains a single editable Main Layer for compatibility.
     */
    private const val FADE_LAYER_ID = "sflip-fade"

    internal fun buildImportLayerStack(project: AnimationProject): List<Layer> {
        AnimationProjectQualityGate.requireValid(project)
        if (!AnimationLayerRouting.hasExplicitLayerRouting(project.frames)) {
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
        val requiredCount = AnimationLayerRouting.requiredLayerCount(project.frames)
        val artworkLayers = (1..requiredCount).mapNotNull { layerIndex ->
            val populatedFrames = project.frames.mapIndexedNotNull { frameIndex, frame ->
                val content = AnimationLayerRouting.contentForLayer(frame, layerIndex)
                frameIndex.takeIf { content.strokes.isNotEmpty() || content.fills.isNotEmpty() }
            }.toSet()
            if (populatedFrames.isEmpty()) {
                null
            } else {
                Layer(
                    name = project.layerNames[layerIndex]?.trim()?.take(64)?.takeIf { it.isNotEmpty() }
                        ?: when (layerIndex) {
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
        val fade = project.fades.keys.takeIf { it.isNotEmpty() }?.let {
            Layer(name = "Fade to black", id = FADE_LAYER_ID, type = LayerType.RASTER, zIndex = requiredCount + 1, populatedFrames = it.toSet())
        }
        return listOf(paper) + artworkLayers + listOfNotNull(fade)
    }

    /** Renders only the artwork assigned to one explicit Sflip layer onto transparency. */
    internal fun renderLayer(
        frame: AnimationFrame,
        layerIndex: Int,
        width: Int,
        height: Int,
    ): Bitmap {
        require(layerIndex in 1..128) { "Sflip layer index must be between 1 and 128." }
        return renderLayerContent(AnimationLayerRouting.contentForLayer(frame, layerIndex), width, height)
    }

    private fun renderLayerContent(
        content: AnimationLayerRouting.LayerContent,
        width: Int,
        height: Int,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.TRANSPARENT)
        val hasBoundContours = content.strokes.any { it.contourId != null } &&
            content.fills.any { it.targetContourId != null }
        if (hasBoundContours) {
            renderPainterOrder(bitmap, width, height, content.strokes, content.fills)
        } else {
            drawFills(bitmap, width, height, content.strokes, content.fills, StrokeLayer.BACKGROUND)
            drawFills(bitmap, width, height, content.strokes, content.fills, StrokeLayer.FOREGROUND)
            drawStrokes(bitmap, width, height, content.strokes)
        }
        return bitmap
    }

    internal fun renderFrame(frame: AnimationFrame, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        val hasBoundBackground = frame.backgroundStrokes.any { it.contourId != null } &&
            frame.backgroundFills.any { it.targetContourId != null }
        val hasBoundForeground = frame.foregroundStrokes.any { it.contourId != null } &&
            frame.foregroundFills.any { it.targetContourId != null }
        if (hasBoundBackground) {
            renderPainterOrder(bitmap, width, height, frame.backgroundStrokes, frame.backgroundFills)
        } else {
            drawFills(bitmap, width, height, frame.backgroundStrokes, frame.backgroundFills, StrokeLayer.BACKGROUND)
            drawStrokes(bitmap, width, height, frame.backgroundStrokes)
        }
        if (hasBoundForeground) {
            renderPainterOrder(bitmap, width, height, frame.foregroundStrokes, frame.foregroundFills)
        } else {
            drawFills(bitmap, width, height, frame.foregroundStrokes, frame.foregroundFills, StrokeLayer.FOREGROUND)
            drawStrokes(bitmap, width, height, frame.foregroundStrokes)
        }
        return bitmap
    }

    /**
     * Paints each compiled blueprint part's fill immediately followed by its own outline stroke
     * in depth order, preventing X-ray outline bleed across overlapping multi-part shapes and
     * eliminating nested-polygon fill ambiguity.
     */
    private fun renderPainterOrder(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        strokes: List<NormalizedStroke>,
        fills: List<FillTarget>,
    ) {
        val fillsByContourId = LinkedHashMap<String, MutableList<FillTarget>>()
        val unboundFills = mutableListOf<FillTarget>()
        fills.forEach { fill ->
            val targetId = fill.targetContourId
            if (targetId != null) {
                fillsByContourId.getOrPut(targetId) { mutableListOf() }.add(fill)
            } else {
                unboundFills += fill
            }
        }
        val row = IntArray(width)
        val intersections = ArrayList<Float>(32)
        strokes.forEach { stroke ->
            val cid = stroke.contourId
            if (cid != null) {
                val bound = fillsByContourId.remove(cid)
                bound?.forEach { fill ->
                    if (stroke.points.size >= 4) {
                        scanlineFillPolygon(bitmap, width, height, stroke.points, colorFor(fill.colorRole), row, intersections)
                    }
                }
                // Storybook line: a deep, warm shade of the shape's own paint instead of black ink.
                val fillColor = bound?.lastOrNull()?.let { colorFor(it.colorRole) }
                if (fillColor != null && stroke.colorRole == ColorRole.OUTLINE) {
                    drawSingleStroke(bitmap, width, height, stroke, inkFor(fillColor))
                    return@forEach
                }
            }
            drawSingleStroke(bitmap, width, height, stroke)
        }
        // Any remaining unbound fills use the strict smallest-closed-contour fallback.
        val leftovers = unboundFills + fillsByContourId.values.flatten()
        if (leftovers.isNotEmpty()) {
            drawFills(bitmap, width, height, strokes, leftovers, StrokeLayer.BACKGROUND)
            drawFills(bitmap, width, height, strokes, leftovers, StrokeLayer.FOREGROUND)
        }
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
        if (candidates.isEmpty()) return
        val closedCandidates = candidates.filter { isClosedContour(it.points) }
        val byContourId = candidates.mapNotNull { s -> s.contourId?.let { it to s } }.toMap()
        val row = IntArray(width)
        val intersections = ArrayList<Float>(32)

        fills.filter { it.layer == layer }.forEach { fill ->
            val direct = fill.targetContourId?.let { byContourId[it] }
            val match = direct
                ?: closedCandidates.asSequence()
                    .filter { stroke -> containsPoint(stroke.points, fill.point) }
                    .minByOrNull { stroke -> polygonArea(stroke.points) }
                ?: candidates.asSequence()
                    .filter { stroke -> containsPoint(stroke.points, fill.point) }
                    .minByOrNull { stroke -> polygonArea(stroke.points) }
                ?: return@forEach
            scanlineFillPolygon(bitmap, width, height, match.points, colorFor(fill.colorRole), row, intersections)
        }
    }

    private fun scanlineFillPolygon(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        points: List<PointF>,
        color: Int,
        row: IntArray,
        intersections: ArrayList<Float>,
    ) {
        val minY = floor(points.minOf { it.y }.coerceIn(0f, 1f) * height).toInt().coerceIn(0, height - 1)
        val maxY = ceil(points.maxOf { it.y }.coerceIn(0f, 1f) * height).toInt().coerceIn(0, height - 1)
        val paint = GouachePaint.span(
            minX = floor(points.minOf { it.x }.coerceIn(0f, 1f) * width).toInt(),
            maxX = ceil(points.maxOf { it.x }.coerceIn(0f, 1f) * width).toInt(),
            minY = minY,
            maxY = maxY,
            color = color,
            skyLike = color == colorFor(ColorRole.SKY_BG),
        )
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
                if (right >= left) GouachePaint.paintRow(row, left, right, y, color, paint, activeStyle.grain)
                i += 2
            }
            bitmap.setPixels(row, 0, width, 0, y, width, 1)
        }
    }

    internal fun isClosedContour(points: List<PointF>): Boolean {
        if (points.size < 4) return false
        val first = points.first()
        val last = points.last()
        return kotlin.math.abs(first.x - last.x) <= 0.035f &&
            kotlin.math.abs(first.y - last.y) <= 0.035f
    }

    private fun sameLayerContent(
        a: AnimationLayerRouting.LayerContent,
        b: AnimationLayerRouting.LayerContent,
    ): Boolean {
        if (a.strokes.size != b.strokes.size || a.fills.size != b.fills.size) return false
        for (i in a.strokes.indices) {
            val sa = a.strokes[i]
            val sb = b.strokes[i]
            if (sa.layer != sb.layer || sa.colorRole != sb.colorRole ||
                sa.layerIndex != sb.layerIndex || sa.contourId != sb.contourId ||
                sa.points.size != sb.points.size
            ) return false
            for (p in sa.points.indices) {
                if (sa.points[p].x != sb.points[p].x || sa.points[p].y != sb.points[p].y) return false
            }
        }
        for (i in a.fills.indices) {
            val fa = a.fills[i]
            val fb = b.fills[i]
            if (fa.layer != fb.layer || fa.colorRole != fb.colorRole ||
                fa.layerIndex != fb.layerIndex || fa.targetContourId != fb.targetContourId ||
                fa.point.x != fb.point.x || fa.point.y != fb.point.y
            ) return false
        }
        return true
    }

    /** Absolute shoelace area; the smallest containing contour is the most specific fill target. */
    private fun polygonArea(points: List<PointF>): Float {
        if (points.size < 3) return Float.POSITIVE_INFINITY
        var twiceArea = 0f
        points.indices.forEach { index ->
            val current = points[index]
            val next = points[(index + 1) % points.size]
            twiceArea += current.x * next.y - next.x * current.y
        }
        return kotlin.math.abs(twiceArea) * 0.5f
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
        strokes.forEach { stroke -> drawSingleStroke(bitmap, width, height, stroke) }
    }

    /**
     * Hand-inked line: anti-aliased, wider than a pen dab, with slow width swells along the contour
     * (deterministic per contour, so held cels stay pixel-identical) and tapered ends on open strokes.
     * Coverage is accumulated per stroke (max, not sum) and composited once, so overlapping
     * segments do not darken the soft edge.
     */
    /** Style used by the render helpers below; set for the duration of one [importProject] call. */
    @Volatile
    internal var activeStyle: SflipStyle = SflipStyle.CINEMATIC_GOUACHE

    private fun inkFor(fill: Int): Int {
        if (activeStyle.warmInk) {
            // Soft dark warm brown line, only slightly tinted by its fill.
            fun warm(c: Int, w: Int) = (c * 0.12f + w * 0.65f).toInt()
            return android.graphics.Color.rgb(warm((fill shr 16) and 0xFF, 104), warm((fill shr 8) and 0xFF, 66), warm(fill and 0xFF, 48))
        }
        fun ch(c: Int, warm: Int) = (c * 0.3f + warm * 0.3f).toInt()
        return android.graphics.Color.rgb(ch((fill shr 16) and 0xFF, 92), ch((fill shr 8) and 0xFF, 58), ch(fill and 0xFF, 44))
    }

    private fun drawSingleStroke(bitmap: Bitmap, width: Int, height: Int, stroke: NormalizedStroke, colorOverride: Int? = null) {
        if (stroke.points.size < 2) return
        val pts = stroke.points.map {
            PointF(it.x.coerceIn(0f, 1f) * (width - 1), it.y.coerceIn(0f, 1f) * (height - 1))
        }
        val closed = pts.size > 3 && kotlin.math.hypot(pts.first().x - pts.last().x, pts.first().y - pts.last().y) < 1.5f
        val cum = FloatArray(pts.size)
        for (i in 1 until pts.size) cum[i] = cum[i - 1] + kotlin.math.hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)
        val total = cum.last().coerceAtLeast(1f)
        // Small features (eyes, brows) get a finer line so faces stay readable.
        val base = (width * 0.0017f * (total / (width * 0.12f)).coerceIn(0.4f, 1f)).coerceAtLeast(1.2f)
        val phase = ((stroke.contourId?.hashCode() ?: 0) and 0xFFFF) / 65535f * 6.2832f
        val taperLen = (total * 0.3f).coerceAtMost(base * 10f)
        fun radiusAt(s: Float): Float {
            var f = 1f + 0.22f * kotlin.math.sin(s / (base * 28f) + phase)
            if (!closed) f *= (kotlin.math.min(s, total - s) / taperLen).coerceIn(0.25f, 1f)
            return base * f
        }
        val pad = ceil(base * 1.3f + 1f).toInt()
        val minX = (pts.minOf { it.x }.toInt() - pad).coerceIn(0, width - 1)
        val maxX = (pts.maxOf { it.x }.toInt() + pad).coerceIn(0, width - 1)
        val minY = (pts.minOf { it.y }.toInt() - pad).coerceIn(0, height - 1)
        val maxY = (pts.maxOf { it.y }.toInt() + pad).coerceIn(0, height - 1)
        val boxW = maxX - minX + 1
        val boxH = maxY - minY + 1
        // shortcut: one coverage byte per pixel of the stroke's bounding box (≤ 2 MB at 1080p); tile it if frames grow past 4K.
        val cover = ByteArray(boxW * boxH)
        for (i in 0 until pts.lastIndex) {
            val a = pts[i]
            val b = pts[i + 1]
            val ra = radiusAt(cum[i])
            val rb = radiusAt(cum[i + 1])
            val dx = b.x - a.x
            val dy = b.y - a.y
            val lenSq = (dx * dx + dy * dy).coerceAtLeast(1e-6f)
            val reach = ceil(kotlin.math.max(ra, rb) + 1f).toInt()
            val x0 = (kotlin.math.min(a.x, b.x).toInt() - reach).coerceAtLeast(minX)
            val x1 = (kotlin.math.max(a.x, b.x).toInt() + reach).coerceAtMost(maxX)
            val y0 = (kotlin.math.min(a.y, b.y).toInt() - reach).coerceAtLeast(minY)
            val y1 = (kotlin.math.max(a.y, b.y).toInt() + reach).coerceAtMost(maxY)
            for (y in y0..y1) {
                val row = (y - minY) * boxW - minX
                for (x in x0..x1) {
                    val t = (((x - a.x) * dx + (y - a.y) * dy) / lenSq).coerceIn(0f, 1f)
                    val ex = x - (a.x + dx * t)
                    val ey = y - (a.y + dy * t)
                    val c = ((ra + (rb - ra) * t) + 0.5f - kotlin.math.sqrt(ex * ex + ey * ey)).coerceIn(0f, 1f)
                    val v = (c * 255f).toInt()
                    if (v > (cover[row + x].toInt() and 0xFF)) cover[row + x] = v.toByte()
                }
            }
        }
        val color = colorOverride ?: colorFor(stroke.colorRole)
        val cr = (color shr 16) and 0xFF
        val cg = (color shr 8) and 0xFF
        val cb = color and 0xFF
        val buf = IntArray(boxW * boxH)
        bitmap.getPixels(buf, 0, boxW, minX, minY, boxW, boxH)
        for (i in buf.indices) {
            val v = cover[i].toInt() and 0xFF
            if (v == 0) continue
            if (v == 255) { buf[i] = color; continue }
            val sa = v / 255f
            val d = buf[i]
            val da = ((d ushr 24) and 0xFF) / 255f
            val oa = sa + da * (1f - sa)
            val k = da * (1f - sa)
            fun ch(s: Int, dc: Int) = ((s * sa + dc * k) / oa).toInt().coerceIn(0, 255)
            buf[i] = ((oa * 255f).toInt() shl 24) or (ch(cr, (d shr 16) and 0xFF) shl 16) or
                (ch(cg, (d shr 8) and 0xFF) shl 8) or ch(cb, d and 0xFF)
        }
        bitmap.setPixels(buf, 0, boxW, minX, minY, boxW, boxH)
    }

    /** Every non-background layer of [frame] drawn onto one transparent bitmap. */
    /** A painted frame made ready for the timeline: the scene fade (if any) darkens it. Returns a new bitmap. */
    internal fun finishPainted(painted: Bitmap, fade: Float?): Bitmap {
        val out = painted.copy(Bitmap.Config.ARGB_8888, true)
        if (fade != null && fade > 0f) Canvas(out).drawColor(android.graphics.Color.argb((fade.coerceIn(0f, 1f) * 255).toInt(), 0, 0, 0))
        return out
    }

    internal fun characterOverlay(frame: AnimationFrame, bgIndex: Int, layerCount: Int, w: Int, h: Int): Bitmap =
        layersOverlay(frame, (1..layerCount).filter { it != bgIndex }, w, h)

    /** The given layers of [frame] drawn onto one transparent bitmap. */
    internal fun layersOverlay(frame: AnimationFrame, indices: List<Int>, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        indices.forEach { i ->
            renderLayer(frame, i, w, h).also { canvas.drawBitmap(it, 0f, 0f, null); it.recycle() }
        }
        return out
    }

    /**
     * Steady background, painted characters: takes [painted] pixels only where [overlay] has art,
     * grown and feathered by a few pixels, and [backdrop] everywhere else.
     */
    internal fun keepPaintNearCharacters(backdrop: Bitmap, painted: Bitmap, overlay: Bitmap, radius: Int = 6): Bitmap {
        val w = backdrop.width
        val h = backdrop.height
        val bg = pixels(backdrop)
        blendInto(bg, pixels(painted), featherMask(overlay, radius))
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(bg, 0, w, 0, 0, w, h) }
    }

    /**
     * Only moving characters are redrawn: starts from the [previous] finished frame, puts the backdrop back
     * where moving characters were ([movingBefore]), keeps the old paint of still characters ([still]),
     * and takes new paint only around moving characters now ([movingNow]).
     */
    internal fun repaintMovingOnly(
        previous: Bitmap, backdrop: Bitmap, painted: Bitmap,
        movingNow: Bitmap, movingBefore: Bitmap, still: Bitmap, radius: Int = 6,
    ): Bitmap {
        val w = previous.width
        val h = previous.height
        val old = pixels(previous)
        val out = old.copyOf()
        blendInto(out, pixels(backdrop), featherMask(movingBefore, radius))
        blendInto(out, old, featherMask(still, radius))
        blendInto(out, pixels(painted), featherMask(movingNow, radius))
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { setPixels(out, 0, w, 0, 0, w, h) }
    }

    /** Mean per-channel difference (0..255) between two same-size bitmaps, sampled on every 7th pixel. */
    internal fun meanPixelDifference(a: Bitmap, b: Bitmap): Float {
        val pa = pixels(a)
        val pb = pixels(b)
        var sum = 0L
        var n = 0
        var i = 0
        while (i < pa.size) {
            val x = pa[i]; val y = pb[i]
            sum += kotlin.math.abs(((x shr 16) and 0xFF) - ((y shr 16) and 0xFF)) + kotlin.math.abs(((x shr 8) and 0xFF) - ((y shr 8) and 0xFF)) + kotlin.math.abs((x and 0xFF) - (y and 0xFF))
            n += 3
            i += 7
        }
        return if (n == 0) 0f else sum.toFloat() / n
    }

    private const val FLICKER_JUMP = 6f

    private fun pixels(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }

    /** 1 on and a few pixels around the overlay's art, fading to 0. */
    private fun featherMask(overlay: Bitmap, radius: Int): FloatArray {
        val w = overlay.width
        val h = overlay.height
        val alpha = pixels(overlay)
        var m = FloatArray(w * h) { if ((alpha[it] ushr 24) > 0) 1f else 0f }
        m = boxBlur(m, w, h, radius).let { grown -> FloatArray(grown.size) { if (grown[it] > 0f) 1f else 0f } }
        return boxBlur(m, w, h, radius)
    }

    private fun blendInto(dst: IntArray, src: IntArray, mask: FloatArray) {
        for (i in dst.indices) {
            val k = mask[i]
            if (k <= 0f) continue
            val a = dst[i]
            val b = src[i]
            fun mix(shift: Int) = (((a shr shift) and 0xFF) * (1f - k) + ((b shr shift) and 0xFF) * k).toInt()
            dst[i] = (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
        }
    }

    /** Separable box blur (running sums), edges clamped. */
    private fun boxBlur(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        val n = 2f * r + 1f
        for (y in 0 until h) {
            var sum = 0f
            for (x in -r..r) sum += src[y * w + x.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[y * w + x] = sum / n
                sum += src[y * w + (x + r + 1).coerceAtMost(w - 1)] - src[y * w + (x - r).coerceAtLeast(0)]
            }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (y in -r..r) sum += tmp[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) {
                out[y * w + x] = sum / n
                sum += tmp[(y + r + 1).coerceAtMost(h - 1) * w + x] - tmp[(y - r).coerceAtLeast(0) * w + x]
            }
        }
        return out
    }

    /** The contiguous background layers (by Sflip layer index) the painted backdrops replace; fails loudly otherwise. */
    internal fun backdropLayerIds(layers: List<Layer>, frameCount: Int, indices: Set<Int>): Set<String> {
        require(frameCount <= MAX_HOLD_EXPOSURE_FRAMES) { "Painted backdrops need a project of at most $MAX_HOLD_EXPOSURE_FRAMES frames." }
        return indices.map { index ->
            val layer = layers.singleOrNull { it.id == "sflip-layer-$index" && it.name.endsWith("• background") }
                ?: throw IllegalArgumentException("Painted backdrop $index has no matching background layer.")
            val frames = layer.populatedFrames
            require(frames.max() - frames.min() + 1 == frames.size) { "Painted backdrop layer ${layer.name} must cover one unbroken frame range." }
            layer.id
        }.toSet()
    }

    /**
     * Every background layer (Sflip layer index) with the frames it covers, in story order: one per scene.
     * A layer with no drawn content in any frame counts as covering the whole project.
     */
    internal fun backgroundRanges(project: AnimationProject): List<Pair<Int, IntRange>> =
        project.layerNames.filterValues { it.endsWith("• background") }.keys.map { index ->
            val drawn = project.frames.indices.filter { f ->
                AnimationLayerRouting.contentForLayer(project.frames[f], index).let { it.strokes.isNotEmpty() || it.fills.isNotEmpty() }
            }
            index to if (drawn.isEmpty()) project.frames.indices else drawn.first()..drawn.last()
        }.sortedBy { it.second.first }

    /** Scales [src] to cover width×height and crops the overflow (no stretching). */
    internal fun coverCrop(src: Bitmap, width: Int, height: Int): Bitmap {
        val scale = maxOf(width / src.width.toFloat(), height / src.height.toFloat())
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(
            src,
            android.graphics.Matrix().apply {
                setScale(scale, scale)
                postTranslate((width - src.width * scale) / 2f, (height - src.height * scale) / 2f)
            },
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return out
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

    private fun colorFor(role: ColorRole): Int {
        val style = activeStyle
        if (style.warmInk && role == ColorRole.OUTLINE) return android.graphics.Color.rgb(92, 58, 44)
        val c = baseColorFor(role)
        if (style.pastel <= 0f) return c
        fun lift(v: Int) = (v + (255 - v) * style.pastel).toInt()
        return android.graphics.Color.rgb(lift(android.graphics.Color.red(c)), lift(android.graphics.Color.green(c)), lift(android.graphics.Color.blue(c)))
    }

    private fun baseColorFor(role: ColorRole): Int = when (role) {
        ColorRole.OUTLINE -> android.graphics.Color.rgb(31, 34, 43)
        ColorRole.SKY_BG -> android.graphics.Color.rgb(151, 207, 239)
        ColorRole.GROUND_PROP -> android.graphics.Color.rgb(117, 169, 116)
        ColorRole.CHARACTER, ColorRole.SKIN -> android.graphics.Color.rgb(245, 202, 158)
        ColorRole.ACCENT -> android.graphics.Color.rgb(242, 145, 83)
        ColorRole.RED -> android.graphics.Color.rgb(220, 38, 38)
        ColorRole.HAIR -> android.graphics.Color.rgb(69, 48, 43)
        ColorRole.FABRIC -> android.graphics.Color.rgb(75, 112, 151)
        ColorRole.SHADOW -> android.graphics.Color.rgb(77, 72, 93)
        ColorRole.HIGHLIGHT -> android.graphics.Color.rgb(255, 231, 170)
        ColorRole.WOOD -> android.graphics.Color.rgb(139, 90, 58)
        ColorRole.METAL -> android.graphics.Color.rgb(156, 165, 176)
        ColorRole.WATER -> android.graphics.Color.rgb(70, 144, 194)
        ColorRole.FOLIAGE -> android.graphics.Color.rgb(84, 145, 78)
        ColorRole.STONE -> android.graphics.Color.rgb(130, 132, 137)
        ColorRole.DISTANT_HILL -> android.graphics.Color.rgb(146, 176, 172)
        ColorRole.CLOUD -> android.graphics.Color.rgb(247, 244, 236)
    }
}

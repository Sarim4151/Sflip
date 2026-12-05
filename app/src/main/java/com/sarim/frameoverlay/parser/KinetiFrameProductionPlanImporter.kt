package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.donnclab.kinetiframe.core.actor.document.PerformanceLimits
import com.donnclab.kinetiframe.core.contracts.StoreResult
import com.donnclab.kinetiframe.core.document.ActorPlacementReference
import com.donnclab.kinetiframe.core.document.AssetKind
import com.donnclab.kinetiframe.core.document.AudioClipPlacement
import com.donnclab.kinetiframe.core.document.Layer
import com.donnclab.kinetiframe.core.document.LayerType
import com.donnclab.kinetiframe.core.document.ProjectAsset
import com.donnclab.kinetiframe.core.document.ProjectDocument
import com.donnclab.kinetiframe.core.document.ProjectSaveDocument
import com.donnclab.kinetiframe.core.document.StageDimensions
import com.donnclab.kinetiframe.studio.render.FrameCacheManager
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationEditorRoute
import com.sarim.frameoverlay.model.AnimationFeature
import com.sarim.frameoverlay.model.AnimationFeatureCapability
import com.sarim.frameoverlay.model.AnimationCapabilityStatus
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationRouteCapabilityReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun interface AnimationAssetResolver {
    fun resolve(asset: AnimationAssetPlan): File
}

class AppPrivateAnimationAssetResolver(context: Context) : AnimationAssetResolver {
    private val root = File(context.applicationContext.filesDir, "animation-assets").canonicalFile

    override fun resolve(asset: AnimationAssetPlan): File {
        val relativePath = asset.relativePath
            ?: throw IllegalArgumentException("Asset " + asset.id + " has no app-private relative path.")
        val resolved = File(root, relativePath).canonicalFile
        require(resolved.path.startsWith(root.path + File.separator)) {
            "Asset " + asset.id + " resolves outside app-private animation-assets."
        }
        require(resolved.isFile) { "Animation asset is missing: " + asset.id }
        return resolved
    }
}

data class NativeAnimationImportResult(
    val projectId: String,
    val importedCels: Int,
    val heldExposureFrames: Int,
    val importedAudioClips: Int,
    val capabilityReport: AnimationRouteCapabilityReport,
    val importedActors: Int = 0,
    val importedPerformances: Int = 0,
    val importedActorPlacements: Int = 0,
)

object KinetiFrameProductionPlanImporter {
    private const val MAX_IMPORT_FRAMES = 1_000
    private const val MAX_STAGE_PIXELS = 8_294_400L
    private const val MAX_AUDIO_TRACKS = 6
    private const val IMPORT_CACHE_BYTES = 24 * 1024 * 1024
    private val SUPPORTED_IMAGE_MIME_TYPES = setOf("image/png", "image/jpeg", "image/webp")
    private val SUPPORTED_AUDIO_MIME_TYPES = setOf("audio/wav", "audio/x-wav")

    fun capabilityReport() = AnimationRouteCapabilityReport(
        route = AnimationEditorRoute.NATIVE_SFLIP,
        adapterVersion = "2",
        features = listOf(
            AnimationFeatureCapability(AnimationFeature.FRAME_BY_FRAME_CELS, AnimationCapabilityStatus.SUPPORTED),
            AnimationFeatureCapability(AnimationFeature.EXPOSURE_HOLDS, AnimationCapabilityStatus.SUPPORTED),
            AnimationFeatureCapability(
                AnimationFeature.RIGGED_ACTORS,
                AnimationCapabilityStatus.SUPPORTED,
                "Custom-v1 and template rigs with arbitrary joint IDs, revisioned raster artwork, and native ActorRepository persistence.",
            ),
            AnimationFeatureCapability(
                AnimationFeature.PERFORMANCE_CURVES,
                AnimationCapabilityStatus.PARTIAL,
                "Pose keys, artwork variant keys, and root-motion curves are authored natively; Bezier curve and IK contact editing remain in studio.",
            ),
            AnimationFeatureCapability(
                AnimationFeature.MIXED_RIG_AND_DRAWN_SCENES,
                AnimationCapabilityStatus.SUPPORTED,
                "Rigged actor placements composite natively alongside multi-layer frame-by-frame raster cels and exposure holds.",
            ),
            AnimationFeatureCapability(AnimationFeature.AUDIO_TRACKS, AnimationCapabilityStatus.PARTIAL, "PCM16 mono WAV placements are supported."),
            AnimationFeatureCapability(AnimationFeature.SCENE_CHECKPOINTS, AnimationCapabilityStatus.PARTIAL, "One native project is bounded to 1,000 frames (matching CelExposureIndex); use AutomaticFrameScheduler.planTimelineSegments for longer productions."),
            AnimationFeatureCapability(AnimationFeature.SEMANTIC_VISUAL_QA, AnimationCapabilityStatus.NOT_IMPLEMENTED),
        ),
    )

    suspend fun importPlan(
        context: Context,
        plan: AnimationProductionPlan,
        assetResolver: AnimationAssetResolver = AppPrivateAnimationAssetResolver(context),
        onProgress: (completed: Int, total: Int) -> Unit = { _, _ -> },
    ): NativeAnimationImportResult = withContext(Dispatchers.IO) {
        AnimationProductionPlanValidator.requireValid(plan)
        validateSupportedFeatures(plan)

        val assetsById = plan.assets.associateBy { it.id }
        val subjectsById = plan.subjects.associateBy { it.id }
        val riggedActions = plan.actions.filter {
            it.method == AnimationMethod.RIGGED || it.method == AnimationMethod.HYBRID
        }
        val riggedSubjectIds = riggedActions.map { it.subjectId }.distinct()
        val resolvedRigsBySubjectId = riggedSubjectIds.associateWith { subjectId ->
            KinetiFrameRiggedActorAdapter.loadAndValidateRigDefinition(
                plan = plan,
                subject = subjectsById.getValue(subjectId),
                assetResolver = assetResolver,
            )
        }

        val celAndAudioAssetIds = buildSet {
            plan.cels.mapNotNullTo(this) { it.assetId }
            plan.audioClips.mapTo(this) { it.assetId }
        }
        val resolvedAssets = celAndAudioAssetIds.associateWith { assetId ->
            assetResolver.resolve(assetsById.getValue(assetId)).also { file ->
                require(file.isFile) { "Animation asset is missing: " + assetId }
            }
        }

        val app = context.applicationContext as? KinetiFrameApplication
            ?: error("The native Animation Studio application container is unavailable.")
        val container = app.container
        val safeName = plan.name.trim().take(48).ifBlank { "Sflip Animation" }
        val stage = StageDimensions(plan.stage.widthPx, plan.stage.heightPx)
        val layers = buildNativeLayerStack(plan)
        val created = container.projectCatalog.create(name = safeName, stage = stage, fps = plan.fps)
        val manifest = when (created) {
            is StoreResult.Value -> created.value
            is StoreResult.Failure -> throw IllegalStateException(created.message, created.cause)
        }

        val createdActorIds = mutableListOf<String>()
        try {
            val projectDirectory = container.projectOpener.projectDirectory(manifest.projectId)
            val assetDirectory = File(projectDirectory, "project-assets/sflip")
            require(assetDirectory.mkdirs() || assetDirectory.isDirectory) { "Could not create native project asset directory." }

            val copiedFiles = mutableMapOf<String, File>()
            val projectAssets = mutableMapOf<String, ProjectAsset>()
            celAndAudioAssetIds.forEach { assetId ->
                val asset = assetsById.getValue(assetId)
                val destination = File(assetDirectory, assetId + "." + extensionFor(asset))
                resolvedAssets.getValue(assetId).copyTo(destination, overwrite = false)
                copiedFiles[assetId] = destination
                val isImage = asset.mimeType.startsWith("image/", ignoreCase = true)
                val dimensions = if (isImage) readImageDimensions(destination) else 0 to 0
                projectAssets[assetId] = ProjectAsset(
                    id = assetId,
                    kind = if (isImage) AssetKind.IMPORTED_IMAGE else AssetKind.AUDIO,
                    sourcePath = destination.absolutePath,
                    width = dimensions.first,
                    height = dimensions.second,
                )
            }

            val totalWorkItems = (plan.cels.size + riggedActions.size).coerceAtLeast(1)
            val frameCache = FrameCacheManager(
                cacheDir = File(projectDirectory, "frames"),
                scope = this,
                maxRamBytes = IMPORT_CACHE_BYTES,
            )
            plan.cels.sortedWith(compareBy({ it.startFrame }, { it.layerId })).forEachIndexed { index, cel ->
                val assetId = cel.assetId ?: error("Cel " + cel.id + " has no generated artwork asset.")
                val bitmap = decodeImageToStage(copiedFiles.getValue(assetId), stage)
                frameCache.putFrame(cel.layerId, cel.startFrame, bitmap)
                if (cel.endFrameExclusive - cel.startFrame > 1) {
                    frameCache.holdDrawing(
                        layerId = cel.layerId,
                        first = cel.startFrame,
                        last = cel.endFrameExclusive - 1,
                        totalFrames = plan.totalFrames,
                        sourceFrame = cel.startFrame,
                    )
                }
                onProgress(index + 1, totalWorkItems)
            }
            if (layers.isNotEmpty() && plan.cels.isNotEmpty()) {
                frameCache.persistAllToDisk(layers.map { it.id }, plan.totalFrames)
            }

            val audioPlacements = createAudioPlacements(plan, copiedFiles)
            val baseProjectDocument = ProjectDocument(
                id = manifest.projectId,
                stage = stage,
                fps = plan.fps,
                layers = layers,
                assets = projectAssets,
                audioClips = audioPlacements.associateBy { it.clipId },
            )

            val now = System.currentTimeMillis()
            val importedActorsBySubjectId = linkedMapOf<String, ImportedNativeActor>()
            resolvedRigsBySubjectId.forEach { (subjectId, rigAndFiles) ->
                val actor = KinetiFrameRiggedActorAdapter.createActorAndRevision(
                    container = container,
                    subject = subjectsById.getValue(subjectId),
                    definition = rigAndFiles.first,
                    artworkFiles = rigAndFiles.second,
                    nowEpochMs = now,
                )
                createdActorIds += actor.manifest.actorId
                importedActorsBySubjectId[subjectId] = actor
            }

            val baseActorZIndex = (layers.maxOfOrNull { it.zIndex } ?: 0) + 1
            val importedPerformances = mutableListOf<com.donnclab.kinetiframe.core.actor.document.PerformanceDocument>()
            val actorPlacements = mutableListOf<ActorPlacementReference>()
            riggedActions.forEachIndexed { actionIndex, action ->
                val subject = subjectsById.getValue(action.subjectId)
                val actor = importedActorsBySubjectId.getValue(action.subjectId)
                val performance = KinetiFrameRiggedActorAdapter.buildAndSavePerformance(
                    container = container,
                    projectId = manifest.projectId,
                    plan = plan,
                    action = action,
                    actor = actor,
                    nowEpochMs = now,
                )
                importedPerformances += performance
                actorPlacements += KinetiFrameRiggedActorAdapter.createAndValidatePlacement(
                    container = container,
                    projectDocument = baseProjectDocument,
                    subject = subject,
                    action = action,
                    actor = actor,
                    performance = performance,
                    defaultZIndex = baseActorZIndex + actionIndex,
                )
                onProgress(plan.cels.size + actionIndex + 1, totalWorkItems)
            }

            val linkedCels = frameCache.exposures()
            val saveDocument = ProjectSaveDocument(
                project = baseProjectDocument.copy(
                    actorPlacements = actorPlacements.associateBy { it.placementId },
                ),
                frameLayers = (0 until plan.totalFrames).associateWith { layers },
                totalFrames = plan.totalFrames,
                linkedCels = linkedCels,
            )
            val saved = container.projectSaver.save(
                projectId = manifest.projectId,
                document = saveDocument,
                draftFrames = null,
                time = System.currentTimeMillis(),
                frames = frameCache,
            )
            when (saved) {
                is StoreResult.Value -> Unit
                is StoreResult.Failure -> throw IllegalStateException(saved.message, saved.cause)
            }

            val reopened = when (val result = container.projectOpener.open(manifest.projectId, null)) {
                is StoreResult.Value -> result.value
                is StoreResult.Failure -> throw IllegalStateException(result.message, result.cause)
            }
            check(reopened.project.stage.width == stage.width && reopened.project.stage.height == stage.height) {
                "Native stage dimensions did not survive save/reopen."
            }
            check(reopened.project.fps == plan.fps && reopened.totalFrames == plan.totalFrames) {
                "Native FPS or frame count did not survive save/reopen."
            }
            check(reopened.linkedCels == linkedCels) { "Native exposure holds did not survive save/reopen." }
            check(reopened.project.audioClips.size == audioPlacements.size) {
                "Native audio placements did not survive save/reopen."
            }
            check(reopened.project.actorPlacements.size == actorPlacements.size) {
                "Native actor placements did not survive save/reopen."
            }
            actorPlacements.forEach { expected ->
                val actual = reopened.project.actorPlacements[expected.placementId]
                    ?: error("Actor placement '${expected.placementId}' did not survive save/reopen.")
                check(
                    actual.actorId == expected.actorId &&
                        actual.actorRevisionId == expected.actorRevisionId &&
                        actual.performanceId == expected.performanceId &&
                        actual.startFrame == expected.startFrame &&
                        actual.durationFrames == expected.durationFrames,
                ) {
                    "Actor placement '${expected.placementId}' metadata did not survive save/reopen."
                }
                check(container.actors.load(actual.actorId) is StoreResult.Value) {
                    "Native actor '${actual.actorId}' could not be reloaded after save."
                }
                check(container.performances.load(manifest.projectId, actual.performanceId) is StoreResult.Value) {
                    "Native performance '${actual.performanceId}' could not be reloaded after save."
                }
                KinetiFrameRiggedActorAdapter.verifyPlacementRenderable(
                    container = container,
                    placement = actual,
                    projectId = manifest.projectId,
                    fps = plan.fps,
                    frame = actual.startFrame,
                )
            }

            val allUsedAssetIds = buildSet {
                addAll(celAndAudioAssetIds)
                importedActorsBySubjectId.values.forEach { addAll(it.usedAssetIds) }
            }
            writePlanManifest(projectDirectory, plan, manifest.projectId, allUsedAssetIds)
            NativeAnimationImportResult(
                projectId = manifest.projectId,
                importedCels = plan.cels.size,
                heldExposureFrames = plan.cels.sumOf { (it.endFrameExclusive - it.startFrame - 1).coerceAtLeast(0) },
                importedAudioClips = audioPlacements.size,
                capabilityReport = capabilityReport(),
                importedActors = importedActorsBySubjectId.size,
                importedPerformances = importedPerformances.size,
                importedActorPlacements = actorPlacements.size,
            )
        } catch (error: Throwable) {
            container.projectCatalog.delete(manifest.projectId)
            KinetiFrameRiggedActorAdapter.rollbackActors(container, createdActorIds)
            throw error
        }
    }

    internal fun validateSupportedFeatures(plan: AnimationProductionPlan) {
        require(plan.fps in 1..30) { "Native KinetiFrame supports 1–30 FPS; requested " + plan.fps + "." }
        require(plan.totalFrames <= MAX_IMPORT_FRAMES) {
            "Native KinetiFrame projects support up to $MAX_IMPORT_FRAMES frames (CelExposureIndex limit); slice longer productions with AutomaticFrameScheduler.planTimelineSegments."
        }
        require(plan.stage.widthPx >= 64 && plan.stage.heightPx >= 64) { "Native stage dimensions must be at least 64 by 64 pixels." }
        require(plan.stage.widthPx.toLong() * plan.stage.heightPx.toLong() <= MAX_STAGE_PIXELS) {
            "Native adapter supports up to 4K-class stage pixel counts on this phone."
        }
        val riggedActions = plan.actions.filter {
            it.method == AnimationMethod.RIGGED || it.method == AnimationMethod.HYBRID
        }
        require(plan.cels.isNotEmpty() || riggedActions.isNotEmpty()) {
            "Native import needs at least one raster artwork cel or rigged/hybrid action."
        }
        require(plan.cels.all { !it.assetId.isNullOrBlank() }) {
            "Every native cel needs a generated/imported artwork asset; pending artwork briefs cannot be rendered yet."
        }
        val assets = plan.assets.associateBy { it.id }
        val subjects = plan.subjects.associateBy { it.id }
        riggedActions.forEach { action ->
            val subject = subjects[action.subjectId]
                ?: throw IllegalArgumentException("Rigged action '${action.id}' references unknown subject '${action.subjectId}'.")
            val rigAssetId = subject.rigDefinitionAssetId
            require(!rigAssetId.isNullOrBlank()) {
                "Rigged action '${action.id}' requires subject '${subject.id}' to provide a rigDefinitionAssetId."
            }
            val rigAsset = assets[rigAssetId]
                ?: throw IllegalArgumentException("Rigged action '${action.id}' references unknown rig definition asset '$rigAssetId'.")
            require(!rigAsset.referenceOnly) {
                "Reference-only asset '$rigAssetId' cannot be used as a native rig definition."
            }
            require(KinetiFrameRiggedActorAdapter.isSupportedRigMimeType(rigAsset.mimeType)) {
                "Native rig definitions must use JSON (application/json); asset '$rigAssetId' uses '${rigAsset.mimeType}'."
            }
            val durationMicros = (action.endFrameExclusive - action.startFrame).toLong() * 1_000_000L / plan.fps
            require(durationMicros in 1L..PerformanceLimits.MAX_DURATION_MICROS) {
                "Rigged action '${action.id}' exceeds KinetiFrame's 2-minute performance duration limit."
            }
        }
        plan.cels.forEach { cel ->
            val mime = assets.getValue(cel.assetId!!).mimeType.lowercase()
            require(mime in SUPPORTED_IMAGE_MIME_TYPES) {
                "Native cels support PNG, JPEG and WebP artwork; asset " + cel.assetId + " uses " + mime + "."
            }
        }
        plan.audioClips.forEach { clip ->
            require(clip.trackIndex in 0 until MAX_AUDIO_TRACKS) { "Native audio track index must be 0 through 5." }
            val mime = assets.getValue(clip.assetId).mimeType.lowercase()
            require(mime in SUPPORTED_AUDIO_MIME_TYPES) {
                "Native plan audio supports PCM16 mono WAV; asset " + clip.assetId + " uses " + mime + "."
            }
        }
    }

    internal fun buildNativeLayerStack(plan: AnimationProductionPlan): List<Layer> {
        val populated = plan.cels.groupBy { it.layerId }.mapValues { (_, cels) ->
            cels.flatMap { it.startFrame until it.endFrameExclusive }.toSet()
        }
        return plan.layers.sortedBy { it.order }.map { layer ->
            Layer(
                name = layer.name,
                id = layer.id,
                type = LayerType.RASTER,
                zIndex = layer.order,
                populatedFrames = populated[layer.id].orEmpty(),
            )
        }
    }

    internal fun decodeImageToStage(file: File, stage: StageDimensions): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Could not decode image asset: " + file.name }
        val targetMax = max(stage.width, stage.height)
        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > targetMax * 2) sampleSize *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val source = BitmapFactory.decodeFile(file.absolutePath, options) ?: error("Could not decode image asset: " + file.name)
        try {
            val scale = min(stage.width.toFloat() / source.width, stage.height.toFloat() / source.height)
            val width = (source.width * scale).roundToInt().coerceIn(1, stage.width)
            val height = (source.height * scale).roundToInt().coerceIn(1, stage.height)
            val scaled = Bitmap.createScaledBitmap(source, width, height, true)
            val output = Bitmap.createBitmap(stage.width, stage.height, Bitmap.Config.ARGB_8888)
            val left = (stage.width - width) / 2
            val top = (stage.height - height) / 2
            val row = IntArray(width)
            try {
                for (y in 0 until height) {
                    scaled.getPixels(row, 0, width, 0, y, width, 1)
                    output.setPixels(row, 0, width, left, top + y, width, 1)
                }
            } catch (error: Throwable) {
                output.recycle()
                throw error
            } finally {
                if (scaled !== source) scaled.recycle()
            }
            return output
        } finally {
            source.recycle()
        }
    }

    private fun readImageDimensions(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        require(options.outWidth > 0 && options.outHeight > 0) { "Could not read image dimensions: " + file.name }
        return options.outWidth to options.outHeight
    }

    private fun createAudioPlacements(plan: AnimationProductionPlan, copiedFiles: Map<String, File>): List<AudioClipPlacement> =
        plan.audioClips.map { clip ->
            val file = copiedFiles.getValue(clip.assetId)
            val metadata = Pcm16WavWriter.inspect(file)
            val sourceFrames = samplesToFramesCeil(metadata.dataBytes.toLong() / 2L, plan.fps, metadata.sampleRateHz)
            val plannedFrames = clip.endFrameExclusive - clip.startFrame
            require(abs(sourceFrames - plannedFrames) <= 1) {
                "Audio clip " + clip.id + " duration does not match its WAV source; trim or regenerate before import."
            }
            AudioClipPlacement(
                clipId = clip.id,
                assetId = clip.assetId,
                trackIndex = clip.trackIndex,
                label = clip.label,
                startFrame = clip.startFrame,
                durationFrames = plannedFrames,
                waveformPeaks = Pcm16WavWriter.readWaveformPeaks(file),
                sourceDurationMicros = metadata.durationMicros,
            )
        }

    private fun samplesToFramesCeil(samples: Long, fps: Int, sampleRate: Int): Int {
        val numerator = Math.multiplyExact(samples, fps.toLong())
        val frames = numerator / sampleRate.toLong() + if (numerator % sampleRate.toLong() == 0L) 0L else 1L
        require(frames <= Int.MAX_VALUE)
        return frames.toInt()
    }

    private fun extensionFor(asset: AnimationAssetPlan): String = when (asset.mimeType.lowercase()) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/webp" -> "webp"
        "audio/wav", "audio/x-wav" -> "wav"
        else -> error("Unsupported native asset MIME type: " + asset.mimeType)
    }

    private fun writePlanManifest(projectDirectory: File, plan: AnimationProductionPlan, projectId: String, usedAssetIds: Set<String>) {
        val root = JSONObject()
            .put("manifestVersion", 1)
            .put("planSchemaVersion", plan.schemaVersion)
            .put("planId", plan.id)
            .put("nativeProjectId", projectId)
            .put("projectName", plan.name)
            .put("fps", plan.fps)
            .put("totalFrames", plan.totalFrames)
            .put("styleProfile", plan.styleProfile ?: JSONObject.NULL)
            .put("stage", JSONObject().put("widthPx", plan.stage.widthPx).put("heightPx", plan.stage.heightPx))
        val assets = JSONArray()
        plan.assets.forEach { asset ->
            assets.put(JSONObject()
                .put("id", asset.id).put("role", asset.role).put("mimeType", asset.mimeType)
                .put("origin", asset.origin.name).put("relativePath", asset.relativePath ?: JSONObject.NULL)
                .put("sourceUrl", asset.sourceUrl ?: JSONObject.NULL).put("author", asset.author ?: JSONObject.NULL)
                .put("license", asset.license ?: JSONObject.NULL).put("licenseUrl", asset.licenseUrl ?: JSONObject.NULL)
                .put("sha256", asset.sha256 ?: JSONObject.NULL).put("aiDisclosure", asset.aiDisclosure ?: JSONObject.NULL)
                .put("referenceOnly", asset.referenceOnly).put("incorporatedInProject", usedAssetIds.contains(asset.id)))
        }
        root.put("assets", assets)
        val scenes = JSONArray()
        plan.scenes.forEach { scenes.put(JSONObject().put("id", it.id).put("title", it.title).put("startFrame", it.startFrame).put("endFrameExclusive", it.endFrameExclusive)) }
        root.put("scenes", scenes)
        val shots = JSONArray()
        plan.shots.forEach { shots.put(JSONObject().put("id", it.id).put("sceneId", it.sceneId).put("startFrame", it.startFrame).put("endFrameExclusive", it.endFrameExclusive).put("description", it.description).put("cameraIntent", it.cameraIntent ?: JSONObject.NULL)) }
        root.put("shots", shots)
        val subjects = JSONArray()
        plan.subjects.forEach { subjects.put(JSONObject().put("id", it.id).put("name", it.name).put("kind", it.kind).put("species", it.species ?: JSONObject.NULL).put("visualIdentity", it.visualIdentity).put("animationMethod", it.animationMethod.name).put("rigDefinitionAssetId", it.rigDefinitionAssetId ?: JSONObject.NULL).put("approvedModelSheetAssetIds", JSONArray(it.approvedModelSheetAssetIds)).put("continuityLocks", JSONArray(it.continuityLocks))) }
        root.put("subjects", subjects)
        val layers = JSONArray()
        plan.layers.forEach { layers.put(JSONObject().put("id", it.id).put("name", it.name).put("order", it.order).put("role", it.role).put("subjectId", it.subjectId ?: JSONObject.NULL)) }
        root.put("layers", layers)
        val cels = JSONArray()
        plan.cels.forEach { cels.put(JSONObject().put("id", it.id).put("layerId", it.layerId).put("subjectId", it.subjectId ?: JSONObject.NULL).put("assetId", it.assetId ?: JSONObject.NULL).put("startFrame", it.startFrame).put("endFrameExclusive", it.endFrameExclusive).put("artworkBrief", it.artworkBrief ?: JSONObject.NULL)) }
        root.put("cels", cels)
        val actions = JSONArray()
        plan.actions.forEach { action ->
            val poses = JSONArray()
            action.keyPoses.forEach { pose ->
                val transforms = JSONObject()
                pose.jointTransforms.forEach { (jointId, t) -> transforms.put(jointId, JSONObject().put("x", t.x).put("y", t.y).put("rotationDegrees", t.rotationDegrees).put("scaleX", t.scaleX).put("scaleY", t.scaleY)) }
                poses.put(JSONObject().put("frameIndex", pose.frameIndex).put("description", pose.description).put("expression", pose.expression ?: JSONObject.NULL).put("artworkAssetId", pose.artworkAssetId ?: JSONObject.NULL).put("jointTransforms", transforms))
            }
            actions.put(JSONObject().put("id", action.id).put("sceneId", action.sceneId).put("shotId", action.shotId ?: JSONObject.NULL).put("subjectId", action.subjectId).put("startFrame", action.startFrame).put("endFrameExclusive", action.endFrameExclusive).put("actionName", action.actionName).put("motionIntent", action.motionIntent).put("method", action.method.name).put("keyPoses", poses))
        }
        root.put("actions", actions)
        val audio = JSONArray()
        plan.audioClips.forEach { audio.put(JSONObject().put("id", it.id).put("assetId", it.assetId).put("startFrame", it.startFrame).put("endFrameExclusive", it.endFrameExclusive).put("trackIndex", it.trackIndex).put("label", it.label)) }
        root.put("audioClips", audio)
        val destination = File(projectDirectory, "sflip-animation-plan.json")
        val temporary = File(projectDirectory, "sflip-animation-plan.json.tmp")
        FileOutputStream(temporary).use { output ->
            output.write(root.toString(2).toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
        if (!temporary.renameTo(destination)) {
            temporary.copyTo(destination, overwrite = true)
            temporary.delete()
        }
    }
}

package com.sarim.frameoverlay.service

import android.content.Context
import com.sarim.frameoverlay.model.AnimationCapabilityStatus
import com.sarim.frameoverlay.model.AnimationEditorRoute
import com.sarim.frameoverlay.model.AnimationFeature
import com.sarim.frameoverlay.model.AnimationFeatureCapability
import com.sarim.frameoverlay.model.AnimationMethod
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.model.AnimationRouteCapabilityReport
import com.sarim.frameoverlay.parser.AnimationAssetResolver
import com.sarim.frameoverlay.parser.AnimationProjectQualityGate
import com.sarim.frameoverlay.parser.AppPrivateAnimationAssetResolver
import com.sarim.frameoverlay.parser.ImageToStrokesConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FlipaClipAdaptedWorkflow(
    val sceneSpec: FlipaClipSceneSpec,
    val workflowPlan: FlipaClipWorkflowPlan,
    val warnings: List<String>,
    val capabilityReport: AnimationRouteCapabilityReport,
)

data class FlipaClipQueueCompilation(
    val project: AnimationProject,
    val workflowPlan: FlipaClipWorkflowPlan,
    val warnings: List<String>,
    val capabilityReport: AnimationRouteCapabilityReport,
)

/**
 * Translates an editor-independent [AnimationProductionPlan] into verified FlipaClip planner
 * operations and stroke-compiled queue frames. Never silently drops rigged actions, audio
 * placements, or unmaterialized artwork briefs.
 */
object FlipaClipProductionPlanAdapter {
    private val SUPPORTED_IMAGE_MIME_TYPES = setOf("image/png", "image/jpeg", "image/webp")

    fun capabilityReport() = AnimationRouteCapabilityReport(
        route = AnimationEditorRoute.FLIPACLIP,
        adapterVersion = "1",
        features = listOf(
            AnimationFeatureCapability(
                AnimationFeature.FRAME_BY_FRAME_CELS,
                AnimationCapabilityStatus.PARTIAL,
                "Planner operations and contour-traced stroke queues are supported; raster color fills are not preserved by edge tracing.",
            ),
            AnimationFeatureCapability(
                AnimationFeature.EXPOSURE_HOLDS,
                AnimationCapabilityStatus.PARTIAL,
                "Planner emits ExtendExposure/VerifyCelExposure; sequential queue compilation replays artwork frame-by-frame with explicit disclosure.",
            ),
            AnimationFeatureCapability(
                AnimationFeature.RIGGED_ACTORS,
                AnimationCapabilityStatus.NOT_IMPLEMENTED,
                "FlipaClip does not expose a native rigged-actor model; rigged/hybrid actions fail closed.",
            ),
            AnimationFeatureCapability(AnimationFeature.PERFORMANCE_CURVES, AnimationCapabilityStatus.NOT_IMPLEMENTED),
            AnimationFeatureCapability(AnimationFeature.MIXED_RIG_AND_DRAWN_SCENES, AnimationCapabilityStatus.NOT_IMPLEMENTED),
            AnimationFeatureCapability(
                AnimationFeature.AUDIO_TRACKS,
                AnimationCapabilityStatus.NOT_IMPLEMENTED,
                "FlipaClip audio placement automation is not implemented; plans with audioClips fail closed rather than silently dropping audio.",
            ),
            AnimationFeatureCapability(
                AnimationFeature.SCENE_CHECKPOINTS,
                AnimationCapabilityStatus.PARTIAL,
                "Supports up to 10,000 frames and 128 layers per scene run.",
            ),
            AnimationFeatureCapability(AnimationFeature.SEMANTIC_VISUAL_QA, AnimationCapabilityStatus.NOT_IMPLEMENTED),
        ),
    )

    fun validateSupportedFeatures(plan: AnimationProductionPlan) {
        require(plan.fps in 1..30) { "FlipaClip companion supports 1–30 FPS; requested ${plan.fps}." }
        require(plan.totalFrames in 1..FlipaClipWorkflowFrameCompiler.MAX_COMPILED_FRAMES) {
            "FlipaClip plan exceeds ${FlipaClipWorkflowFrameCompiler.MAX_COMPILED_FRAMES} frames; split into scene segments."
        }
        require(plan.layers.size in 1..FlipaClipWorkflowFrameCompiler.MAX_ROUTED_LAYERS) {
            "FlipaClip layer router requires 1 to ${FlipaClipWorkflowFrameCompiler.MAX_ROUTED_LAYERS} layers."
        }
        require(plan.cels.isNotEmpty()) { "FlipaClip plan needs at least one artwork cel." }
        require(plan.cels.all { !it.assetId.isNullOrBlank() }) {
            "Every FlipaClip cel needs a materialized artwork asset; pending artwork briefs cannot be drawn yet."
        }
        val unsupportedActions = plan.actions.filter { it.method != AnimationMethod.FRAME_BY_FRAME }
        require(unsupportedActions.isEmpty()) {
            "FlipaClip adapter does not support rigged/hybrid actions. Unsupported actions: " +
                unsupportedActions.joinToString { it.id }
        }
        require(plan.audioClips.isEmpty()) {
            "FlipaClip adapter does not automate audio track placement; refusing to silently drop ${plan.audioClips.size} audio clip(s)."
        }
        val assets = plan.assets.associateBy { it.id }
        plan.cels.forEach { cel ->
            val mime = assets.getValue(cel.assetId!!).mimeType.lowercase()
            require(mime in SUPPORTED_IMAGE_MIME_TYPES) {
                "FlipaClip cels support PNG, JPEG and WebP artwork; asset ${cel.assetId} uses $mime."
            }
        }
    }

    fun planWorkflow(
        plan: AnimationProductionPlan,
        existingFrameCount: Int = 1,
    ): FlipaClipAdaptedWorkflow {
        AnimationProductionPlanValidator.requireValid(plan)
        validateSupportedFeatures(plan)

        val warnings = mutableListOf<String>()
        val orderedLayers = plan.layers.sortedBy { it.order }.map { layer ->
            val mappedRole = mapLayerRole(layer.role, warnings, layer.id)
            FlipaClipLayerSpec(
                id = layer.id,
                name = layer.name,
                role = mappedRole,
            )
        }
        val celsByLayer = plan.cels.groupBy { it.layerId }
        val celSpecs = buildList {
            orderedLayers.forEach { layerSpec ->
                val firstFrameByAssetId = mutableMapOf<String, Int>()
                celsByLayer[layerSpec.id].orEmpty().sortedBy { it.startFrame }.forEach { cel ->
                    val assetId = cel.assetId!!
                    val existingSourceFrame = firstFrameByAssetId[assetId]
                    if (existingSourceFrame == null) {
                        firstFrameByAssetId[assetId] = cel.startFrame
                        add(
                            FlipaClipCelSpec(
                                layerId = cel.layerId,
                                frameIndex = cel.startFrame,
                                drawingId = assetId,
                                holdThroughFrame = cel.endFrameExclusive - 1,
                            )
                        )
                    } else {
                        add(
                            FlipaClipCelSpec(
                                layerId = cel.layerId,
                                frameIndex = cel.startFrame,
                                drawingId = assetId,
                                holdThroughFrame = cel.endFrameExclusive - 1,
                                duplicateFromFrameIndex = existingSourceFrame,
                            )
                        )
                    }
                }
            }
        }
        val exactDurationMs = (plan.totalFrames.toLong() * 1000L) / plan.fps.toLong()
        val sceneSpec = FlipaClipSceneSpec(
            durationMs = exactDurationMs,
            fps = plan.fps,
            layers = orderedLayers,
            cels = celSpecs,
        )
        val planned = FlipaClipHybridWorkflowPlanner.plan(sceneSpec, existingFrameCount)
        val workflowPlan = when (planned) {
            is FlipaClipPlanResult.Success -> planned.plan
            is FlipaClipPlanResult.Invalid -> throw IllegalArgumentException(
                "FlipaClip planner rejected production plan: " + planned.reasons.joinToString("; ")
            )
        }
        check(workflowPlan.requiredFrameCount == plan.totalFrames) {
            "FlipaClip requiredFrameCount (${workflowPlan.requiredFrameCount}) did not match plan totalFrames (${plan.totalFrames})."
        }
        return FlipaClipAdaptedWorkflow(
            sceneSpec = sceneSpec,
            workflowPlan = workflowPlan,
            warnings = warnings.distinct(),
            capabilityReport = capabilityReport(),
        )
    }

    fun compileForQueue(
        plan: AnimationProductionPlan,
        artworkByAssetId: Map<String, FlipaClipCelArtwork>,
    ): FlipaClipQueueCompilation {
        val adapted = planWorkflow(plan, existingFrameCount = 1)
        val compiled = when (val result = FlipaClipWorkflowFrameCompiler.compile(
            scene = adapted.sceneSpec,
            existingFrameCount = 1,
            artworkByDrawingId = artworkByAssetId,
        )) {
            is FlipaClipWorkflowCompileResult.Success -> result
            is FlipaClipWorkflowCompileResult.Invalid -> throw IllegalArgumentException(
                "FlipaClip frame compiler rejected production plan: " + result.reasons.joinToString("; ")
            )
        }
        val orderedScenes = plan.scenes.sortedBy { it.startFrame }
        val sceneTaggedFrames = compiled.frames.mapIndexed { frameIndex, frame ->
            val matchingIndex = orderedScenes.indexOfFirst { frameIndex in it.startFrame until it.endFrameExclusive }
            if (matchingIndex >= 0) {
                val scene = orderedScenes[matchingIndex]
                frame.copy(
                    sceneIndex = matchingIndex,
                    sceneTitle = scene.title.trim().take(160).ifBlank { "Scene ${matchingIndex + 1}" },
                )
            } else {
                frame
            }
        }
        val safeName = plan.name.trim().take(120).ifBlank { "Sflip Plan" }
        val project = AnimationProject(
            name = safeName,
            fps = plan.fps,
            frames = sceneTaggedFrames,
        )
        AnimationProjectQualityGate.requireValid(project)
        val combinedWarnings = (adapted.warnings + compiled.warnings).distinct()
        return FlipaClipQueueCompilation(
            project = project,
            workflowPlan = compiled.plan,
            warnings = combinedWarnings,
            capabilityReport = adapted.capabilityReport,
        )
    }

    suspend fun compileFromAssets(
        context: Context,
        plan: AnimationProductionPlan,
        assetResolver: AnimationAssetResolver = AppPrivateAnimationAssetResolver(context),
    ): FlipaClipQueueCompilation = withContext(Dispatchers.Default) {
        AnimationProductionPlanValidator.requireValid(plan)
        validateSupportedFeatures(plan)
        val assetsById = plan.assets.associateBy { it.id }
        val usedAssetIds = plan.cels.mapNotNull { it.assetId }.toSet()
        val tracedArtwork = usedAssetIds.associateWith { assetId ->
            val file = assetResolver.resolve(assetsById.getValue(assetId))
            val strokes = ImageToStrokesConverter.extractStrokesFromFile(file)
            require(strokes.isNotEmpty()) {
                "Asset '$assetId' produced zero traceable contour strokes for FlipaClip drawing."
            }
            FlipaClipCelArtwork(strokes = strokes)
        }
        val compiled = compileForQueue(plan, tracedArtwork)
        compiled.copy(
            warnings = (compiled.warnings +
                "Raster cel images were Sobel contour-traced into outline strokes; raster color fills are not drawn.").distinct()
        )
    }

    private fun mapLayerRole(rawRole: String, warnings: MutableList<String>, layerId: String): LayerRole =
        when (rawRole.trim().lowercase()) {
            "background", "environment", "sky", "scenery" -> LayerRole.BACKGROUND
            "midground", "prop", "props" -> LayerRole.MIDGROUND
            "character", "actor", "creature", "subject" -> LayerRole.CHARACTER
            "foreground", "foreground-overlap", "overlap" -> LayerRole.FOREGROUND
            "effects", "effect", "fx", "lighting" -> LayerRole.EFFECTS
            else -> {
                warnings += "Layer '$layerId' role '$rawRole' mapped to default FlipaClip CHARACTER role."
                LayerRole.CHARACTER
            }
        }
}

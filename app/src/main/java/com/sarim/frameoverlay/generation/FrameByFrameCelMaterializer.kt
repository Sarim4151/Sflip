package com.sarim.frameoverlay.generation

import android.content.Context
import com.sarim.frameoverlay.model.AnimationAssetOrigin
import com.sarim.frameoverlay.model.AnimationAssetPlan
import com.sarim.frameoverlay.model.AnimationCelPlan
import com.sarim.frameoverlay.model.AnimationProductionPlan
import com.sarim.frameoverlay.model.AnimationProductionPlanValidator
import com.sarim.frameoverlay.parser.AnimationProductionPlanJsonParser
import com.sarim.frameoverlay.parser.ProductionPlanArtworkMaterializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

data class CelMaterializationResult(
    val updatedPlan: AnimationProductionPlan,
    val materializedCelIds: List<String>,
    val skippedAlreadyReadyCount: Int,
    val failedCels: Map<String, String>,
    val checkpointFile: File,
) {
    val allSucceeded: Boolean get() = failedCels.isEmpty()
}

/**
 * Phase D — Reference-conditioned frame-by-frame raster cel materializer.
 *
 * Converts scheduled pending [AnimationCelPlan]s into editable raster assets under app-private
 * `filesDir/animation-assets/generated/<planId>/`, conditioning every character cel on BOTH:
 * 1. Canonical character model sheets from [CharacterIdentityStore] (identity consistency), AND
 * 2. The immediately preceding materialized cel on the same layer (temporal continuity).
 *
 * Writes an atomic plan checkpoint after every cel so interrupted runs can resume cleanly without
 * regenerating already-materialized frames, and supports targeted single-cel regeneration.
 */
object FrameByFrameCelMaterializer {

    suspend fun materializePendingCels(
        context: Context,
        plan: AnimationProductionPlan,
        providerKind: ArtworkGenerationProviderKind,
        router: ArtworkGenerationRouter,
        characterStore: CharacterIdentityStore? = null,
        environmentId: String? = null,
        environmentStore: EnvironmentLibraryStore? = null,
        stopOnFirstError: Boolean = false,
        onProgress: ((completed: Int, total: Int, celId: String) -> Unit)? = null,
    ): CelMaterializationResult = withContext(Dispatchers.IO) {
        AnimationProductionPlanValidator.requireValid(plan)
        val assetsRoot = File(context.applicationContext.filesDir, "animation-assets").canonicalFile
        val pending = ProductionPlanArtworkMaterializer.pendingArtworkBriefs(plan)
            .sortedWith(compareBy<AnimationCelPlan> { it.layerId }.thenBy { it.startFrame })
        val skipped = plan.cels.size - pending.size

        var currentPlan = plan
        val materializedIds = mutableListOf<String>()
        val failed = LinkedHashMap<String, String>()
        val previousLayerBytes = mutableMapOf<String, Pair<String, ByteArray>>()

        // Seed previous-frame continuity from any already-materialized cels on each layer.
        plan.cels.filter { !it.assetId.isNullOrBlank() }
            .sortedBy { it.startFrame }
            .forEach { cel ->
                val asset = plan.assets.firstOrNull { it.id == cel.assetId }
                val rel = asset?.relativePath
                if (asset != null && !rel.isNullOrBlank()) {
                    val file = File(assetsRoot, rel).canonicalFile
                    if (file.path.startsWith(assetsRoot.path + File.separator) && file.isFile) {
                        previousLayerBytes[cel.layerId] = asset.mimeType to file.readBytes()
                    }
                }
            }

        pending.forEachIndexed { idx, cel ->
            currentCoroutineContext().ensureActive()
            onProgress?.invoke(idx, pending.size, cel.id)

            val refs = buildReferenceStack(
                cel = cel,
                characterStore = characterStore,
                environmentId = environmentId,
                environmentStore = environmentStore,
                previousLayerFrame = previousLayerBytes[cel.layerId],
            )
            val request = buildCelRequest(currentPlan, cel, refs)
            val generated = router.generate(providerKind, request)
            if (generated.isFailure) {
                val msg = generated.exceptionOrNull()?.message ?: "Cel generation failed."
                failed[cel.id] = msg
                if (stopOnFirstError) return@forEachIndexed
                return@forEachIndexed
            }

            val result = generated.getOrThrow()
            currentPlan = bindGeneratedBytesToCel(
                assetsRoot = assetsRoot,
                plan = currentPlan,
                cel = cel,
                result = result,
            )
            previousLayerBytes[cel.layerId] = result.mimeType to result.imageBytes
            materializedIds += cel.id
            writeCheckpoint(assetsRoot, currentPlan)
        }

        onProgress?.invoke(pending.size, pending.size, pending.lastOrNull()?.id.orEmpty())
        val checkpoint = writeCheckpoint(assetsRoot, currentPlan)
        CelMaterializationResult(
            updatedPlan = currentPlan,
            materializedCelIds = materializedIds,
            skippedAlreadyReadyCount = skipped,
            failedCels = failed,
            checkpointFile = checkpoint,
        )
    }

    suspend fun regenerateCel(
        context: Context,
        plan: AnimationProductionPlan,
        celId: String,
        providerKind: ArtworkGenerationProviderKind,
        router: ArtworkGenerationRouter,
        characterStore: CharacterIdentityStore? = null,
        environmentId: String? = null,
        environmentStore: EnvironmentLibraryStore? = null,
        extraDirection: String? = null,
    ): Result<AnimationProductionPlan> = withContext(Dispatchers.IO) {
        runCatching {
            AnimationProductionPlanValidator.requireValid(plan)
            val cel = plan.cels.firstOrNull { it.id == celId }
                ?: throw IllegalArgumentException("Unknown cel ID: $celId")
            val assetsRoot = File(context.applicationContext.filesDir, "animation-assets").canonicalFile
            val prevCel = plan.cels
                .filter { it.layerId == cel.layerId && it.startFrame < cel.startFrame && !it.assetId.isNullOrBlank() }
                .maxByOrNull { it.startFrame }
            val prevFrame = prevCel?.assetId?.let { id ->
                plan.assets.firstOrNull { it.id == id }?.let { asset ->
                    val rel = asset.relativePath ?: return@let null
                    val file = File(assetsRoot, rel).canonicalFile
                    if (file.path.startsWith(assetsRoot.path + File.separator) && file.isFile) {
                        asset.mimeType to file.readBytes()
                    } else {
                        null
                    }
                }
            }
            val refs = buildReferenceStack(
                cel = cel,
                characterStore = characterStore,
                environmentId = environmentId,
                environmentStore = environmentStore,
                previousLayerFrame = prevFrame,
            )
            val request = buildCelRequest(plan, cel, refs, extraDirection = extraDirection)
            val result = router.generate(providerKind, request, allowCache = false).getOrThrow()
            val updated = bindGeneratedBytesToCel(assetsRoot, plan, cel, result)
            writeCheckpoint(assetsRoot, updated)
            updated
        }
    }

    private fun buildReferenceStack(
        cel: AnimationCelPlan,
        characterStore: CharacterIdentityStore?,
        environmentId: String?,
        environmentStore: EnvironmentLibraryStore?,
        previousLayerFrame: Pair<String, ByteArray>?,
    ): List<ArtworkReferenceImage> = buildList {
        if (!cel.subjectId.isNullOrBlank() && characterStore != null) {
            addAll(
                characterStore.loadReferenceImages(
                    cel.subjectId,
                    listOf(CharacterSheetKind.FRONT_VIEW, CharacterSheetKind.EXPRESSION_SHEET),
                ),
            )
        } else if (!environmentId.isNullOrBlank() && environmentStore != null) {
            environmentStore.loadStyleReferenceImage(environmentId)?.let { add(it) }
        }
        if (previousLayerFrame != null) {
            add(
                ArtworkReferenceImage(
                    role = "previous-frame-continuity",
                    mimeType = previousLayerFrame.first,
                    bytes = previousLayerFrame.second,
                ),
            )
        }
    }

    private fun buildCelRequest(
        plan: AnimationProductionPlan,
        cel: AnimationCelPlan,
        references: List<ArtworkReferenceImage>,
        extraDirection: String? = null,
    ): ArtworkGenerationRequest {
        val layer = plan.layers.firstOrNull { it.id == cel.layerId }
        val subject = cel.subjectId?.let { id -> plan.subjects.firstOrNull { it.id == id } }
        val purpose = when {
            cel.subjectId.isNullOrBlank() -> ArtworkGenerationPurpose.ENVIRONMENT_LAYER
            cel.artworkBrief?.contains("IN_BETWEEN", ignoreCase = true) == true -> ArtworkGenerationPurpose.ANIMATION_IN_BETWEEN_CEL
            cel.artworkBrief?.contains("BREAKDOWN", ignoreCase = true) == true -> ArtworkGenerationPurpose.ANIMATION_BREAKDOWN_CEL
            else -> ArtworkGenerationPurpose.ANIMATION_KEY_CEL
        }
        val prompt = buildString {
            append("2D hand-drawn animation cel for layer '${layer?.name ?: cel.layerId}' ")
            append("(frames ${cel.startFrame}..${cel.endFrameExclusive - 1}). ")
            if (subject != null) {
                append("Maintain exact character identity: ${subject.visualIdentity} ")
            }
            append(cel.artworkBrief?.trim().orEmpty().ifEmpty { "Clean animated frame matching previous cel continuity." })
            if (references.any { it.role == "previous-frame-continuity" }) {
                append(" Preserve proportions, line weight, and palette from the attached previous-frame continuity reference while advancing the pose naturally.")
            }
            if (!extraDirection.isNullOrBlank()) {
                append(" Director correction: ${extraDirection.trim()}.")
            }
        }
        val isBackground = layer?.role.equals("sky", ignoreCase = true) || layer?.role.equals("background", ignoreCase = true)
        return ArtworkGenerationRequest(
            purpose = purpose,
            prompt = prompt,
            negativePrompt = "3D render, photorealistic, text, watermark, duplicated static pose, broken anatomy",
            widthPx = plan.stage.widthPx.coerceIn(64, 2048),
            heightPx = plan.stage.heightPx.coerceIn(64, 2048),
            styleProfile = plan.styleProfile ?: "hand-drawn 2D anime, clean organic linework, cel shading",
            transparentBackground = !isBackground,
            referenceImages = references,
            subjectId = cel.subjectId,
            celId = cel.id,
        )
    }

    private fun bindGeneratedBytesToCel(
        assetsRoot: File,
        plan: AnimationProductionPlan,
        cel: AnimationCelPlan,
        result: ArtworkGenerationResult,
    ): AnimationProductionPlan {
        val ext = mimeToFileExtension(result.mimeType)
        val existingIds = plan.assets.mapTo(mutableSetOf()) { it.id }
        var assetId = "gen-${cel.id}"
        var suffix = 2
        while (assetId in existingIds) {
            assetId = "gen-${cel.id}-$suffix"
            suffix++
        }
        val relativePath = "generated/${plan.id}/$assetId.$ext"
        val dest = File(assetsRoot, relativePath).canonicalFile
        require(dest.path.startsWith(assetsRoot.path + File.separator)) {
            "Generated cel destination escapes animation-assets: $relativePath"
        }
        dest.parentFile?.mkdirs()
        val temp = File(dest.parentFile, "${dest.name}.tmp.${abs(System.nanoTime())}")
        FileOutputStream(temp).use { it.write(result.imageBytes) }
        if (dest.exists()) dest.delete()
        check(temp.renameTo(dest)) { "Could not commit generated cel file $relativePath." }

        val layerRole = plan.layers.firstOrNull { it.id == cel.layerId }?.role ?: "cel"
        val asset = AnimationAssetPlan(
            id = assetId,
            role = "generated-$layerRole-cel",
            mimeType = result.mimeType,
            origin = AnimationAssetOrigin.AI_GENERATED,
            relativePath = relativePath,
            sha256 = result.sha256,
            aiDisclosure = result.aiDisclosure,
            referenceOnly = false,
            incorporated = true,
        )
        val updatedPlan = plan.copy(
            assets = plan.assets + asset,
            cels = plan.cels.map { existing ->
                if (existing.id == cel.id) existing.copy(assetId = assetId) else existing
            },
        )
        AnimationProductionPlanValidator.requireValid(updatedPlan)
        return updatedPlan
    }

    private fun writeCheckpoint(assetsRoot: File, plan: AnimationProductionPlan): File {
        val file = File(assetsRoot, "generated/${plan.id}/plan-checkpoint.json").canonicalFile
        require(file.path.startsWith(assetsRoot.path + File.separator)) {
            "Checkpoint path escapes animation-assets."
        }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp.${abs(System.nanoTime())}")
        temp.writeText(AnimationProductionPlanJsonParser.toJson(plan).toString(2), Charsets.UTF_8)
        if (file.exists()) file.delete()
        check(temp.renameTo(file)) { "Could not commit generated plan checkpoint." }
        return file
    }
}

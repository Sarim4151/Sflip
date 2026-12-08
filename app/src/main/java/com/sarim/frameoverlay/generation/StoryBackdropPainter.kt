package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.sarim.frameoverlay.model.AnimationProject

/** Paints one story backdrop with the local painter (laptop or phone) before studio import. */
object StoryBackdropPainter {
    class Outcome(val backdrop: Bitmap?, val status: String)

    /**
     * Returns no backdrop, with the reason, when no painter is set up or the project has several
     * background layers. Throws when a set-up painter fails: never a silent switch to shapes.
     */
    suspend fun paint(context: Context, script: String, project: AnimationProject): Outcome {
        val provider = LocalOnDeviceGenerationProvider(context)
        if (!provider.isConfigured()) return Outcome(null, "No painter set up: background drawn with shapes.")
        val backgrounds = project.layerNames.values.count { it.endsWith("• background") }
        if (backgrounds != 1) {
            return Outcome(null, "Painted background skipped: $backgrounds background layers (one painting per scene is not built yet).")
        }
        // shortcut: prompt is the raw story text, so the painter may add characters to the scenery; upgrade to the plan's environment description.
        val request = ArtworkGenerationRequest(
            purpose = ArtworkGenerationPurpose.ENVIRONMENT_LAYER,
            prompt = "empty storybook scenery, wide establishing shot, no people, no animals, setting of: ${script.trim().take(300)}",
            widthPx = 768,
            heightPx = 432,
            negativePrompt = "people, person, child, character, animal, creature",
            seed = script.trim().hashCode().toLong(),
        )
        val result = try {
            ArtworkGenerationRouter(context, listOf(provider)).generate(ArtworkGenerationProviderKind.LOCAL_ON_DEVICE, request).getOrThrow()
        } catch (e: Throwable) {
            throw IllegalStateException("Background painting failed: ${e.message}", e)
        } finally {
            LocalPainterModel.unload() // free ~2 GB before the import renders cels
        }
        val bitmap = BitmapFactory.decodeByteArray(result.imageBytes, 0, result.imageBytes.size)
            ?: error("Background painting returned an unreadable image.")
        val note = (listOf("Frame-by-frame painting needs the laptop painter, so only the background is painted. Background painted by ${result.modelId}${if (result.cached) " (cached)" else ""} in ${result.elapsedMs / 1000}s.") + result.warnings).joinToString(" ")
        return Outcome(bitmap, note)
    }

    /**
     * Frame-by-frame painting: returns a function that repaints one frame's pose sketch, or null when
     * no laptop painter is paired (the phone runtime cannot repaint sketches). Every frame uses the
     * same seed and prompt so the painted look stays steady from frame to frame.
     */
    fun framePainter(context: Context, script: String): (suspend (Bitmap) -> Bitmap)? {
        if (LaptopPainter.load(context) == null) return null
        val router = ArtworkGenerationRouter(context, listOf(LocalOnDeviceGenerationProvider(context)))
        val seed = script.trim().hashCode().toLong()
        return { guide ->
            val sketch = java.io.ByteArrayOutputStream().use { out -> guide.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
            val request = ArtworkGenerationRequest(
                purpose = ArtworkGenerationPurpose.ANIMATION_KEY_CEL,
                prompt = "storybook animation frame: ${script.trim().take(300)}",
                widthPx = guide.width,
                heightPx = guide.height,
                seed = seed,
                referenceImages = listOf(ArtworkReferenceImage(LocalOnDeviceGenerationProvider.GUIDE_ROLE, "image/png", sketch)),
            )
            val result = router.generate(ArtworkGenerationProviderKind.LOCAL_ON_DEVICE, request).getOrElse {
                throw IllegalStateException("Painting a frame failed: ${it.message}", it)
            }
            BitmapFactory.decodeByteArray(result.imageBytes, 0, result.imageBytes.size) ?: error("Painted frame is unreadable.")
        }
    }
}

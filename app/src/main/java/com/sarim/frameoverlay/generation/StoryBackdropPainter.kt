package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.parser.KinetiFrameProjectImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Paints one story backdrop with the local painter (laptop or phone) before studio import. */
object StoryBackdropPainter {
    class Outcome(val backdrop: Bitmap?, val status: String)

    // The laptop's reading of the last story, shared by the backdrop and the frame prompts.
    private var briefCache: Pair<String, LaptopPainter.Brief>? = null

    private fun briefFor(script: String) = briefCache?.takeIf { it.first == script.trim() }?.second

    /** Asks the laptop to read the story. Returns the brief, or the reason it was not used (never silent). */
    private suspend fun readStory(context: Context, script: String): Pair<LaptopPainter.Brief?, String?> {
        briefFor(script)?.let { return it to null }
        val laptop = LaptopPainter.load(context) ?: return null to null
        return try {
            val brief = withContext(Dispatchers.IO) { LaptopPainter.describe(laptop, script) }
            briefCache = script.trim() to brief
            brief to null
        } catch (e: Exception) {
            null to "Laptop did not read the story (${e.message}); painting from the raw story words."
        }
    }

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
        if (project.frames.size > KinetiFrameProjectImporter.MAX_HOLD_EXPOSURE_FRAMES) {
            // The importer can only hold one painted cel up to this length; painting first would waste minutes and then fail.
            return Outcome(null, "Painted background skipped: ${project.frames.size} frames is over ${KinetiFrameProjectImporter.MAX_HOLD_EXPOSURE_FRAMES}.")
        }
        val cast = castNames(project)
        val (brief, briefWarning) = readStory(context, script)
        val setting = brief?.scene?.take(200) ?: withoutCast(script, cast).take(300)
        val request = ArtworkGenerationRequest(
            purpose = ArtworkGenerationPurpose.ENVIRONMENT_LAYER,
            prompt = "empty storybook scenery, wide establishing shot, no people, no animals, setting of: $setting",
            widthPx = 768,
            heightPx = 432,
            negativePrompt = (listOf("people, person, child, character, animal, creature") + cast + (brief?.cast?.map { it.first } ?: emptyList())).joinToString(", "),
            seed = script.trim().hashCode().toLong(),
            styleProfile = SflipStyle.load(context).id,
        )
        val result = try {
            ArtworkGenerationRouter(context, listOf(provider)).generate(ArtworkGenerationProviderKind.LOCAL_ON_DEVICE, request).getOrThrow()
        } catch (e: Throwable) {
            throw IllegalStateException("Background painting failed: ${e.message} Fix: turn the laptop painter on, or tap \"Use phone only\" and install the painting model.", e)
        } finally {
            LocalPainterModel.unload() // free ~2 GB before the import renders cels
        }
        val bitmap = BitmapFactory.decodeByteArray(result.imageBytes, 0, result.imageBytes.size)
            ?: error("Background painting returned an unreadable image.")
        val note = (listOf("Background painted by ${result.modelId}${if (result.cached) " (cached)" else ""} in ${result.elapsedMs / 1000}s.") + result.warnings + listOfNotNull(briefWarning, brief?.let { "Story read by ${it.reader}." })).joinToString(" ")
        return Outcome(bitmap, note)
    }

    /**
     * Frame-by-frame painting: returns a function that repaints one frame's pose sketch, or null when
     * no laptop painter is paired (the phone runtime cannot repaint sketches). Every frame uses the
     * same seed and prompt so the painted look stays steady from frame to frame.
     */
    fun framePainter(context: Context, script: String, project: AnimationProject): (suspend (Bitmap) -> Bitmap)? {
        if (LaptopPainter.load(context) == null) return null
        if (project.frames.size > KinetiFrameProjectImporter.MAX_HOLD_EXPOSURE_FRAMES) return null // too long to import as painted frames
        val router = ArtworkGenerationRouter(context, listOf(LocalOnDeviceGenerationProvider(context)))
        val seed = script.trim().hashCode().toLong()
        val cast = castNames(project).joinToString(", ")
        return { guide ->
            val sketch = java.io.ByteArrayOutputStream().use { out -> guide.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
            val request = ArtworkGenerationRequest(
                purpose = ArtworkGenerationPurpose.ANIMATION_KEY_CEL,
                prompt = briefFor(script)?.let { b ->
                    // The painter reads about 60 words: the place, then what each character looks like.
                    "storybook animation frame, ${b.scene.take(120)}. " + b.cast.take(3).joinToString(". ") { (n, look) -> "$n: ${look.take(80)}" }
                } ?: ("storybook animation frame" + (if (cast.isNotEmpty()) " of $cast" else "") + ": ${script.trim().take(300)}"),
                widthPx = guide.width,
                heightPx = guide.height,
                seed = seed,
                styleProfile = SflipStyle.load(context).id,
                referenceImages = listOf(ArtworkReferenceImage(LocalOnDeviceGenerationProvider.GUIDE_ROLE, "image/png", sketch)),
            )
            val result = router.generate(ArtworkGenerationProviderKind.LOCAL_ON_DEVICE, request).getOrElse {
                throw IllegalStateException("Painting a frame failed: ${it.message} Fix: keep the laptop painter on and on the same Wi-Fi.", it)
            }
            BitmapFactory.decodeByteArray(result.imageBytes, 0, result.imageBytes.size) ?: error("Painted frame is unreadable.")
        }
    }

    /** Names of the story's characters and props: every layer that is not background or shadow. */
    internal fun castNames(project: AnimationProject): List<String> =
        project.layerNames.values.map { it.substringBeforeLast(" • ") to it.substringAfterLast(" • ") }
            .filter { (_, role) -> role != "background" && role != "ground" }
            .map { it.first.trim() }.filter { it.isNotEmpty() }.distinct()

    /** The story with the cast's names cut out, so the backdrop prompt names only the place. */
    internal fun withoutCast(script: String, cast: List<String>): String =
        cast.fold(script.trim()) { text, name -> text.replace(Regex("""\b${Regex.escape(name)}\b""", RegexOption.IGNORE_CASE), "") }
            .replace(Regex("""\s+"""), " ").trim()
}

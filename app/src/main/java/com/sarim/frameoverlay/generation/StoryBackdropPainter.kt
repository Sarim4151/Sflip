package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.sarim.frameoverlay.model.AnimationProject
import com.sarim.frameoverlay.parser.DeterministicSceneCardFallback
import com.sarim.frameoverlay.parser.KinetiFrameProjectImporter
import com.sarim.frameoverlay.parser.MultiSceneStoryPlanner
import com.sarim.frameoverlay.parser.WordLessons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Paints one backdrop per scene with the local painter (laptop or phone) before studio import. */
object StoryBackdropPainter {
    /** [backdrops]: painted picture per background layer index (one per scene). */
    class Outcome(val backdrops: Map<Int, Bitmap>, val status: String) {
        val backdrop: Bitmap? get() = backdrops.values.firstOrNull()
    }

    // The laptop's reading of each scene text, shared by the backdrop and the frame prompts.
    private val briefCache = java.util.concurrent.ConcurrentHashMap<String, LaptopPainter.Brief>()

    private fun briefFor(script: String) = briefCache[script.trim()]

    /**
     * Each scene's background layer, its frames and its own text. Scene texts come from the same split
     * the multi-scene planner uses; if the counts differ, every scene is read from the whole story.
     */
    internal fun scenes(script: String, project: AnimationProject): List<Triple<Int, IntRange, String>> {
        val ranges = KinetiFrameProjectImporter.backgroundRanges(project)
        val texts = if (ranges.size > 1) MultiSceneStoryPlanner.splitScenes(script) else emptyList()
        return ranges.mapIndexed { i, (index, frames) -> Triple(index, frames, if (texts.size == ranges.size) texts[i] else script) }
    }

    /** Asks the laptop to read the story. Returns the brief, or the reason it was not used (never silent). */
    private suspend fun readStory(context: Context, script: String): Pair<LaptopPainter.Brief?, String?> {
        briefFor(script)?.let { return it to null }
        val laptop = LaptopPainter.load(context) ?: return null to null
        return try {
            val brief = withContext(Dispatchers.IO) { LaptopPainter.describe(laptop, script, DeterministicSceneCardFallback.bodyWords) }
            briefCache[script.trim()] = brief
            brief to null
        } catch (e: Exception) {
            null to "Laptop did not read the story (${e.message}); painting from the raw story words."
        }
    }

    /**
     * Local AI word teacher, run before planning: a story word the built-in parser cannot draw ("a manticore") is drawn
     * with the body the laptop's story reader says it is closest to ("lion"), at the real height it gives. The lesson
     * starts EXPERIMENTAL and is saved only once a story using it passes both quality checks ([WordLessons.save]).
     * Returns what was taught, or why the laptop could not read the story; null with no laptop or nothing new.
     */
    suspend fun teachWords(context: Context, script: String): String? {
        if (LaptopPainter.load(context) == null) return null
        val (brief, warning) = readStory(context, script)
        if (brief == null) return warning
        val taught = brief.likes.mapNotNull { l ->
            val word = DeterministicSceneCardFallback.unknownStoryNoun(l.name, script) ?: return@mapNotNull null
            if (l.like == word || !DeterministicSceneCardFallback.knows(l.like)) return@mapNotNull null
            WordLessons.approve(word, l.like, "${WordLessons.AI_SOURCE} (${brief.reader})", l.heightM)
            "$word like ${l.like}" + (l.heightM?.let { " (%.2f m)".format(java.util.Locale.ROOT, it) } ?: "")
        }
        return taught.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Laptop AI taught new words: ", postfix = ".")
    }

    /**
     * Paints one backdrop per scene. Returns none, with the reason, when no painter is set up.
     * Throws when a set-up painter fails: never a silent switch to shapes.
     */
    suspend fun paint(context: Context, script: String, project: AnimationProject): Outcome {
        val provider = LocalOnDeviceGenerationProvider(context)
        if (!provider.isConfigured()) return Outcome(emptyMap(), "No painter set up: background drawn with shapes.")
        // Phone painting needs ~2 GB: drop the warm script model first so two big models never share RAM.
        if (LaptopPainter.load(context) == null) com.sarim.frameoverlay.parser.LocalScriptBrain.release()
        val scenes = scenes(script, project)
        if (scenes.isEmpty()) return Outcome(emptyMap(), "Painted background skipped: the project has no background layer.")
        if (project.frames.size > KinetiFrameProjectImporter.MAX_HOLD_EXPOSURE_FRAMES) {
            // The importer can only hold one painted cel up to this length; painting first would waste minutes and then fail.
            return Outcome(emptyMap(), "Painted background skipped: ${project.frames.size} frames is over ${KinetiFrameProjectImporter.MAX_HOLD_EXPOSURE_FRAMES}.")
        }
        val cast = castNames(project)
        val painted = LinkedHashMap<Int, Bitmap>()
        val notes = ArrayList<String>()
        try {
            scenes.forEachIndexed { i, (index, _, text) ->
                val (bitmap, note) = paintScene(context, provider, text, cast)
                painted[index] = bitmap
                notes += if (scenes.size > 1) "Scene ${i + 1}: $note" else note
            }
        } finally {
            LocalPainterModel.unload() // free ~2 GB before the import renders cels
        }
        return Outcome(painted, notes.joinToString(" "))
    }

    private suspend fun paintScene(context: Context, provider: LocalOnDeviceGenerationProvider, script: String, cast: List<String>): Pair<Bitmap, String> {
        val (brief, briefWarning) = readStory(context, script)
        // Myth places first: the painter reads only about 60 words.
        val setting = brief?.scene?.take(200) ?: listOf(MythLexicon.setting(script), withoutCast(script, cast).take(300)).filter { it.isNotEmpty() }.joinToString(". ")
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
        }
        val bitmap = BitmapFactory.decodeByteArray(result.imageBytes, 0, result.imageBytes.size)
            ?: error("Background painting returned an unreadable image.")
        val note = (listOf("Background painted by ${result.modelId}${if (result.cached) " (cached)" else ""} in ${result.elapsedMs / 1000}s.") + result.warnings + listOfNotNull(briefWarning, brief?.let { "Story read by ${it.reader}." })).joinToString(" ")
        return bitmap to note
    }

    /**
     * Frame-by-frame painting: returns a function that repaints one frame's pose sketch, or null when
     * no laptop painter is paired (the phone runtime cannot repaint sketches). Every frame uses the
     * story's seed and its scene's prompt, so the painted look and each character stay steady.
     * Painted frames are cached on disk by sketch, prompt, seed and style: an interrupted Start
     * re-run asks the laptop only for the frames it has not painted yet.
     */
    fun framePainter(context: Context, script: String, project: AnimationProject): (suspend (Bitmap, Int) -> Bitmap)? {
        if (LaptopPainter.load(context) == null) return null
        if (project.frames.size > KinetiFrameProjectImporter.MAX_HOLD_EXPOSURE_FRAMES) return null // too long to import as painted frames
        val router = ArtworkGenerationRouter(context, listOf(LocalOnDeviceGenerationProvider(context)))
        val seed = script.trim().hashCode().toLong()
        val names = castNames(project)
        // With no story reader, myth beings carry their classic look ("Cerberus (huge three-headed black dog)").
        val cast = MythLexicon.withLooks(names).joinToString(", ")
        val mythCast = names.any { MythLexicon.look(it) != null }
        val scenes = scenes(script, project)
        return { guide, frameIndex ->
            val text = scenes.firstOrNull { frameIndex in it.second }?.third ?: script
            val sketch = java.io.ByteArrayOutputStream().use { out -> guide.compress(Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
            val request = ArtworkGenerationRequest(
                purpose = ArtworkGenerationPurpose.ANIMATION_KEY_CEL,
                // Faces come first: the painter reads only about 60 words, and eyes/mouth must follow the script every frame.
                prompt = (project.faceNotes[frameIndex]?.let { "faces painted as: $it. " } ?: "") + (briefFor(text)?.let { b ->
                    "storybook animation frame, ${b.scene.take(120)}. " + b.cast.take(3).joinToString(". ") { (n, look) -> "$n: ${look.take(80)}" }
                } ?: ("storybook animation frame" + (if (cast.isNotEmpty()) " of $cast" else "") + ": ${text.trim().take(300)}")),
                widthPx = guide.width,
                heightPx = guide.height,
                negativePrompt = MythLexicon.NEGATIVE.takeIf { mythCast },
                seed = seed,
                styleProfile = SflipStyle.load(context).id,
                // Same key for the whole story: the laptop keeps its first painted frame as the characters' look.
                subjectId = "look:$seed:${SflipStyle.load(context).id}",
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

package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import com.google.mediapipe.framework.image.BitmapExtractor
import com.google.mediapipe.tasks.vision.imagegenerator.ImageGenerator
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * On-device painting model: Stable Diffusion 1.5 converted for the MediaPipe Image Generator.
 * The owner converts the weights once on a PC, zips the output folder and imports the zip here.
 * Weights live in app-private storage and never ship in the APK or git.
 */
object LocalPainterModel {
    const val MODEL_DIR = "models/painter-sd15"
    const val STYLE =
        "gouache painting, storybook illustration, hand-painted, opaque layered pigment, painterly brush strokes, " +
            "soft warm cinematic light, rich detailed background, atmospheric depth"
    const val NEGATIVE = "photo, 3d render, flat vector, text, watermark, blurry, deformed"

    data class Inspection(val ok: Boolean, val binFiles: Int, val totalBytes: Long, val problem: String?)

    fun modelDir(context: Context) = File(context.filesDir, MODEL_DIR)

    fun isInstalled(context: Context) = inspect(modelDir(context)).ok

    /** Files every MediaPipe-converted Stable Diffusion 1.5 folder has (tokenizer vocab, text encoder, UNet, decoder). */
    val REQUIRED_FILES = listOf(
        "bpe_simple_vocab_16e6.txt",
        "cond_stage_model.transformer.text_model.final_layer_norm.weight.bin",
        "model.diffusion_model.out.2.weight.bin",
        "first_stage_model.decoder.conv_out.weight.bin",
    )

    /**
     * Checks the folder layout written by the converter; the real proof is [selfTest] on the phone.
     */
    fun inspect(dir: File, minBinFiles: Int = 500, minTotalBytes: Long = 1_500_000_000L): Inspection {
        if (!dir.isDirectory) return Inspection(false, 0, 0, "No painting model installed.")
        val bins = dir.listFiles { f -> f.isFile && f.name.endsWith(".bin") }.orEmpty()
        val total = bins.sumOf { it.length() }
        val missing = REQUIRED_FILES.filterNot { File(dir, it).isFile }
        val problem = when {
            missing.isNotEmpty() -> "Painting model folder is missing ${missing.joinToString()}; convert it with tools/convert_painter_model.py."
            bins.size < minBinFiles -> "Painting model folder has ${bins.size} weight files; a converted Stable Diffusion 1.5 folder has about 1,100."
            total < minTotalBytes -> "Painting model weights total ${total / 1_000_000} MB; a converted Stable Diffusion 1.5 folder is about 2 GB."
            else -> null
        }
        return Inspection(problem == null, bins.size, total, problem)
    }

    /**
     * Extracts a zipped converted-model folder into [filesDir]/[MODEL_DIR], replacing the old model
     * only after the new one passes [inspect]. Rejects entries that escape the target folder.
     */
    fun installFromZip(input: InputStream, filesDir: File, minBinFiles: Int = 500, minTotalBytes: Long = 1_500_000_000L): Inspection {
        val target = File(filesDir, MODEL_DIR)
        val staging = File(target.parentFile, "painter-sd15.staging").apply { deleteRecursively(); mkdirs() }
        val stagingRoot = staging.canonicalPath + File.separator
        try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val out = File(staging, entry.name)
                    require(out.canonicalPath.startsWith(stagingRoot)) { "Unsafe path in model zip: ${entry.name}" }
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zip.copyTo(it) }
                    }
                }
            }
            // A zipped folder usually has one top-level directory; use whichever folder holds the weights.
            val weights = sequenceOf(staging).plus(staging.listFiles { f -> f.isDirectory }.orEmpty().asSequence())
                .maxBy { d -> d.listFiles { f -> f.name.endsWith(".bin") }?.size ?: 0 }
            val inspection = inspect(weights, minBinFiles, minTotalBytes)
            if (!inspection.ok) return inspection
            val previous = File(target.parentFile, "painter-sd15.previous").apply { deleteRecursively() }
            if (target.exists()) check(target.renameTo(previous)) { "Could not move the old painting model aside." }
            if (!weights.renameTo(target)) {
                previous.renameTo(target)
                error("Could not move the painting model into place.")
            }
            previous.deleteRecursively()
            return inspection
        } finally {
            staging.deleteRecursively()
        }
    }

    private var generator: ImageGenerator? = null

    /** Paints one 512×512 image. Blocking and slow: call from a background thread. */
    @Synchronized
    fun paint(context: Context, prompt: String, seed: Int, iterations: Int = 20): Bitmap {
        val dir = modelDir(context)
        inspect(dir).problem?.let { throw ArtworkGenerationException(ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE, it) }
        val gen = generator ?: try {
            ImageGenerator.createFromOptions(
                context,
                ImageGenerator.ImageGeneratorOptions.builder().setImageGeneratorModelDirectory(dir.absolutePath).build(),
            ).also { generator = it }
        } catch (t: Throwable) {
            throw ArtworkGenerationException(ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE, "Painting model failed to load: ${t.message}", t)
        }
        val result = try {
            gen.generate(prompt, iterations, seed)
        } catch (t: Throwable) {
            throw ArtworkGenerationException(ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE, "Painting model failed while painting: ${t.message}", t)
        }
        return BitmapExtractor.extract(result.generatedImage())
    }

    /** Frees the ~2 GB model so the script model can load; call after a story's paintings are done. */
    @Synchronized
    fun unload() {
        generator?.close()
        generator = null
    }

    /** Real check on the phone: paints a tiny scene and confirms the picture is not blank. */
    fun selfTest(context: Context): String {
        val start = System.nanoTime()
        val bmp = paint(context, "a red apple on a wooden table, $STYLE", seed = 7, iterations = 8)
        val ms = (System.nanoTime() - start) / 1_000_000
        check(!isBlank(bmp)) { "Painting model returned a blank picture." }
        return "Painting model OK: ${bmp.width}×${bmp.height} picture in ${ms / 1000.0} s (8 steps)."
    }

    internal fun isBlank(bmp: Bitmap): Boolean {
        val seen = HashSet<Int>()
        for (y in 0 until bmp.height step 16) for (x in 0 until bmp.width step 16) {
            val c = bmp.getPixel(x, y)
            seen += Color.rgb(Color.red(c) / 16, Color.green(c) / 16, Color.blue(c) / 16)
            if (seen.size > 8) return false
        }
        return true
    }
}

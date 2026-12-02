package com.sarim.frameoverlay.narration

import android.content.Context
import com.google.mediapipe.tasks.audio.texttospeech.SynthesisOptions
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeech
import com.google.mediapipe.tasks.audio.texttospeech.TextToSpeechOptions
import com.google.mediapipe.tasks.audio.texttospeech.VoiceInfo
import com.google.mediapipe.tasks.core.BaseOptions
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class EstimatedNarrationWordTiming(
    val word: String,
    val startChar: Int,
    val endChar: Int,
    val startSeconds: Float,
    val endSeconds: Float
)

data class KokoroNarrationResult(
    val samples: FloatArray,
    val sampleRateHz: Int,
    val wordTimingEstimates: List<EstimatedNarrationWordTiming>
) {
    val sampleCount: Long get() = samples.size.toLong()
    val durationSeconds: Double get() = sampleCount.toDouble() / sampleRateHz.toDouble()
}

/** Offline Kokoro-82M adapter. Model download is handled separately by KokoroModelStore. */
class KokoroNarrationEngine(context: Context) : AutoCloseable {
    private val cacheDirectory = File(context.cacheDir, "kokoro-litert-cache").apply { mkdirs() }

    @Volatile
    private var task: TextToSpeech? = null

    fun initialize(
        modelFile: File,
        variant: KokoroModelVariant,
        voiceId: String = DEFAULT_VOICE
    ): List<VoiceInfo> {
        require(modelFile.isFile && modelFile.length() == variant.expectedBytes) {
            "The selected Kokoro model is missing or has an unexpected size"
        }
        require(modelFile.name == variant.fileName) {
            "Keep the upstream model filename unchanged: ${variant.fileName}"
        }

        val options = TextToSpeechOptions(
            baseOptions = BaseOptions.builder()
                .setModelAssetPath(modelFile.absolutePath)
                .setDelegate(variant.delegate)
                .build(),
            defaultVoiceId = voiceId,
            defaultLocale = "en-US",
            speakingRate = 1.0f,
            targetBucket = 64,
            cacheDirectory = cacheDirectory.absolutePath
        )
        val created = TextToSpeech.create(options)
        val voices = try {
            created.listVoices().filter { it.locale.startsWith("en", ignoreCase = true) }
        } catch (error: Throwable) {
            created.close()
            throw error
        }
        if (voices.isEmpty()) {
            created.close()
            throw IllegalStateException("Kokoro model did not expose any English voices")
        }

        val previous = task
        task = created
        previous?.close()
        return voices
    }

    suspend fun synthesize(text: String, voiceId: String = DEFAULT_VOICE): KokoroNarrationResult =
        withContext(Dispatchers.Default) {
            require(text.isNotBlank()) { "Narration text cannot be blank" }
            val active = checkNotNull(task) { "Kokoro narration engine has not been initialized" }
            val audio = active.synthesizeAsync(text, SynthesisOptions(voiceId, "en-US"))
            require(audio.sampleRateHz > 0 && audio.samples.isNotEmpty()) {
                "Kokoro returned an empty or invalid PCM result"
            }
            KokoroNarrationResult(
                samples = audio.samples,
                sampleRateHz = audio.sampleRateHz,
                wordTimingEstimates = audio.wordTimestamps.map { timing ->
                    EstimatedNarrationWordTiming(
                        word = timing.word,
                        startChar = timing.startChar,
                        endChar = timing.endChar,
                        startSeconds = timing.startSec,
                        endSeconds = timing.endSec
                    )
                }
            )
        }

    fun cancel() {
        task?.cancel()
    }

    override fun close() {
        val current = task
        task = null
        current?.close()
    }

    companion object {
        const val DEFAULT_VOICE = "af_heart"
        const val VOICE_AUDITION_TEXT = "Imagine a quiet night sky. Every star you see carries a story, and some of those stories began billions of years ago."
    }
}

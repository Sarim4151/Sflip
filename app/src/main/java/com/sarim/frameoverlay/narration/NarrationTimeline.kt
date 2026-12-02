package com.sarim.frameoverlay.narration

/** Word-level timing emitted by a TTS model or offline forced aligner. Offsets are PCM sample indices. */
data class NarrationWordTiming(
    val text: String,
    val startSample: Long,
    val endSampleExclusive: Long,
    val confidence: Float? = null
)

/** Exact timing metadata for one independently generated narration chunk. */
data class NarrationAudioTiming(
    val sampleRateHz: Int,
    val sampleCount: Long,
    val words: List<NarrationWordTiming>
)

data class AlignedNarrationWord(
    val text: String,
    val startFrame: Int,
    val endFrameExclusive: Int,
    val confidence: Float?
)

data class AlignedNarrationChunk(
    val startFrame: Int,
    val endFrameExclusive: Int,
    val words: List<AlignedNarrationWord>
)

/**
 * Maps PCM sample offsets to animation frames without rounded milliseconds.
 * Start boundaries round down and end boundaries round up.
 */
object NarrationFrameMapper {
    fun align(
        audio: NarrationAudioTiming,
        animationFps: Int,
        animationFrameCount: Int,
        offsetFrame: Int = 0
    ): AlignedNarrationChunk {
        require(audio.sampleRateHz > 0) { "Sample rate must be positive" }
        require(audio.sampleCount > 0L) { "Audio must contain samples" }
        require(animationFps in 1..120) { "Animation FPS must be between 1 and 120" }
        require(animationFrameCount > 0) { "Animation must contain frames" }
        require(offsetFrame in 0 until animationFrameCount) { "Narration offset is outside the animation" }

        var previousEnd = 0L
        audio.words.forEachIndexed { index, word ->
            require(word.text.isNotBlank()) { "Word " + index + " is blank" }
            require(word.startSample >= previousEnd) { "Word " + index + " overlaps or is out of order" }
            require(word.endSampleExclusive > word.startSample) { "Word " + index + " has an empty or reversed interval" }
            require(word.endSampleExclusive <= audio.sampleCount) { "Word " + index + " exceeds the audio duration" }
            require(word.confidence == null || (word.confidence.isFinite() && word.confidence in 0f..1f)) {
                "Word " + index + " has invalid confidence"
            }
            previousEnd = word.endSampleExclusive
        }

        val aligned = audio.words.map { word ->
            val start = offsetFrame.toLong() + samplesToFramesFloor(word.startSample, animationFps, audio.sampleRateHz)
            val end = offsetFrame.toLong() + samplesToFramesCeil(word.endSampleExclusive, animationFps, audio.sampleRateHz)
            require(start >= 0L && end > start) { "Word '" + word.text + "' maps to an invalid frame interval" }
            require(end <= animationFrameCount.toLong()) {
                "Word '" + word.text + "' extends beyond the animation; review narration timing"
            }
            AlignedNarrationWord(word.text, start.toInt(), end.toInt(), word.confidence)
        }

        val chunkEnd = offsetFrame.toLong() +
            samplesToFramesCeil(audio.sampleCount, animationFps, audio.sampleRateHz)
        require(chunkEnd <= animationFrameCount.toLong()) {
            "Narration chunk extends beyond the animation; review scene duration"
        }
        return AlignedNarrationChunk(offsetFrame, chunkEnd.toInt(), aligned)
    }

    private fun samplesToFramesFloor(samples: Long, fps: Int, sampleRate: Int): Long =
        Math.multiplyExact(samples, fps.toLong()) / sampleRate.toLong()

    private fun samplesToFramesCeil(samples: Long, fps: Int, sampleRate: Int): Long {
        val numerator = Math.multiplyExact(samples, fps.toLong())
        return numerator / sampleRate.toLong() + if (numerator % sampleRate.toLong() == 0L) 0L else 1L
    }
}

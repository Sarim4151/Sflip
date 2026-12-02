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


/**
 * Converts the word times returned by MediaPipe into PCM sample offsets, then maps them onto
 * animation frames. If the narration is longer than the visual sequence, the returned frame
 * range includes the extension required by the audio track; it never truncates words.
 */
fun alignModelWordTimingsToFrames(
    wordTimings: List<EstimatedNarrationWordTiming>,
    sampleRateHz: Int,
    sampleCount: Long,
    animationFps: Int,
    animationFrameCount: Int
): AlignedNarrationChunk {
    require(sampleRateHz > 0 && sampleCount > 0L) { "Narration audio timing is unavailable" }
    require(animationFps in 1..120) { "Animation FPS must be between 1 and 120" }
    require(animationFrameCount > 0) { "Animation must contain frames before alignment" }

    val words = wordTimings.map { timing ->
        require(timing.startSeconds.isFinite() && timing.endSeconds.isFinite()) {
            "Word '${timing.word}' has non-finite model timestamps"
        }
        val start = kotlin.math.floor(timing.startSeconds.toDouble() * sampleRateHz).toLong()
        val end = kotlin.math.ceil(timing.endSeconds.toDouble() * sampleRateHz).toLong()
        NarrationWordTiming(timing.word, start, end)
    }
    val narrationFrames = kotlin.math.ceil(sampleCount.toDouble() * animationFps / sampleRateHz).toInt()
        .coerceAtLeast(1)
    val timelineFrames = maxOf(animationFrameCount, narrationFrames)
    return NarrationFrameMapper.align(
        audio = NarrationAudioTiming(sampleRateHz, sampleCount, words),
        animationFps = animationFps,
        animationFrameCount = timelineFrames
    )
}

 
/** One generated sentence/phrase, retained as an independently editable WAV. */
data class NarrationSegmentFile(val text: String, val file: java.io.File)

/** Sentence-aware segmentation with safe whitespace splitting for unusually long sentences. */
object NarrationSegmenter {
    fun split(text: String, maxCharacters: Int = 360): List<String> {
        require(maxCharacters >= 40) { "Narration segment limit must be at least 40 characters" }
        val normalized = text.replace("\r\n", "\n").trim()
        if (normalized.isEmpty()) return emptyList()
        val sentences = normalized.split(Regex("(?<=[.!?])\\s+|\\n+")).map { it.trim() }.filter { it.isNotEmpty() }
        val result = mutableListOf<String>()
        sentences.forEach { sentence ->
            if (sentence.length <= maxCharacters) result += sentence
            else {
                var remaining = sentence
                while (remaining.length > maxCharacters) {
                    var splitAt = remaining.lastIndexOf(' ', maxCharacters)
                    if (splitAt < maxCharacters / 2) splitAt = remaining.indexOf(' ', maxCharacters)
                    require(splitAt > 0) { "A long narration token cannot be split safely" }
                    result += remaining.substring(0, splitAt).trim()
                    remaining = remaining.substring(splitAt).trim()
                }
                if (remaining.isNotEmpty()) result += remaining
            }
        }
        return result
    }
}

/** Deletes only generated segment WAVs directly inside the dedicated segment directory. */
object NarrationChunkFileCleanup {
    fun delete(files: Collection<java.io.File>, segmentDirectory: java.io.File) {
        val root = segmentDirectory.canonicalFile
        files.forEach { candidate ->
            runCatching {
                val file = candidate.canonicalFile
                if (file.parentFile == root && Regex("segment_\\d+_\\d+\\.wav").matches(file.name)) {
                    file.delete()
                }
            }
        }
    }
}

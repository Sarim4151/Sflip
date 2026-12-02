package com.sarim.frameoverlay.narration

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

data class Pcm16WavMetadata(
    val sampleRateHz: Int,
    val channels: Int,
    val bitsPerSample: Int,
    val dataOffset: Int,
    val dataBytes: Int
) {
    val durationMicros: Long
        get() = dataBytes.toLong() * 1_000_000L /
            (sampleRateHz.toLong() * channels * (bitsPerSample / 8))
}

/** Writes normalized mono float PCM as a standard 16-bit little-endian WAV file. */
object Pcm16WavWriter {
    fun write(file: File, samples: FloatArray, sampleRateHz: Int) {
        require(sampleRateHz in 8_000..192_000) { "Unsupported PCM sample rate" }
        require(samples.isNotEmpty()) { "Cannot write an empty WAV file" }
        val dataBytes = Math.multiplyExact(samples.size, 2)
        require(dataBytes <= Int.MAX_VALUE - 36) { "WAV data exceeds the RIFF size limit" }
        file.parentFile?.mkdirs()

        FileOutputStream(file).use { output ->
            output.writeAscii("RIFF")
            output.writeIntLe(36 + dataBytes)
            output.writeAscii("WAVE")
            output.writeAscii("fmt ")
            output.writeIntLe(16)
            output.writeShortLe(1)
            output.writeShortLe(1)
            output.writeIntLe(sampleRateHz)
            output.writeIntLe(sampleRateHz * 2)
            output.writeShortLe(2)
            output.writeShortLe(16)
            output.writeAscii("data")
            output.writeIntLe(dataBytes)

            val buffer = ByteArray(16 * 1024)
            var index = 0
            while (index < samples.size) {
                val count = minOf(buffer.size / 2, samples.size - index)
                var cursor = 0
                repeat(count) {
                    val value = samples[index++].coerceIn(-1f, 1f)
                    val pcm = if (value <= -1f) -32768 else (value * 32767f).roundToInt()
                    buffer[cursor++] = (pcm and 0xff).toByte()
                    buffer[cursor++] = ((pcm shr 8) and 0xff).toByte()
                }
                output.write(buffer, 0, cursor)
            }
            output.fd.sync()
        }
    }

    /** Reads and validates the exact PCM16 mono WAV format emitted by [write]. */
    fun inspect(file: File): Pcm16WavMetadata {
        require(file.isFile && file.length() >= WAV_HEADER_BYTES) { "Narration WAV is missing or truncated" }
        val header = ByteArray(WAV_HEADER_BYTES)
        FileInputStream(file).use { input ->
            var offset = 0
            while (offset < header.size) {
                val count = input.read(header, offset, header.size - offset)
                require(count > 0) { "Narration WAV header is truncated" }
                offset += count
            }
        }
        require(String(header, 0, 4, Charsets.US_ASCII) == "RIFF") { "Narration file is not a RIFF WAV" }
        require(String(header, 8, 4, Charsets.US_ASCII) == "WAVE") { "Narration file is not a WAV file" }
        require(String(header, 12, 4, Charsets.US_ASCII) == "fmt ") { "Unsupported WAV format chunk" }
        require(String(header, 36, 4, Charsets.US_ASCII) == "data") { "Unsupported WAV data chunk layout" }

        val values = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        require(values.getShort(20).toInt() == PCM_FORMAT) { "Narration WAV must contain uncompressed PCM" }
        val channels = values.getShort(22).toInt()
        val sampleRate = values.getInt(24)
        val blockAlign = values.getShort(32).toInt()
        val bits = values.getShort(34).toInt()
        val dataBytes = values.getInt(40)
        require(channels == 1 && bits == 16) { "Narration WAV must be mono 16-bit PCM" }
        require(sampleRate in 8_000..192_000) { "Narration WAV has an invalid sample rate" }
        require(blockAlign == channels * bits / 8) { "Narration WAV has an invalid block alignment" }
        require(dataBytes > 0 && dataBytes % blockAlign == 0) { "Narration WAV has invalid PCM data length" }
        require(file.length() >= WAV_HEADER_BYTES.toLong() + dataBytes) { "Narration WAV data is truncated" }
        return Pcm16WavMetadata(sampleRate, channels, bits, WAV_HEADER_BYTES, dataBytes)
    }

    /** Computes a compact waveform once for the editor timeline, without loading the whole file. */
    fun readWaveformPeaks(file: File, bucketCount: Int = DEFAULT_WAVEFORM_BUCKETS): List<Float> {
        require(bucketCount in 1..4096) { "Invalid waveform bucket count" }
        val metadata = inspect(file)
        val sampleCount = metadata.dataBytes / 2
        val peaks = FloatArray(bucketCount)
        BufferedInputStream(FileInputStream(file)).use { input ->
            var skipped = 0
            while (skipped < metadata.dataOffset) {
                val count = input.skip((metadata.dataOffset - skipped).toLong()).toInt()
                if (count > 0) skipped += count else {
                    require(input.read() >= 0) { "Narration WAV data is truncated" }
                    skipped++
                }
            }
            repeat(sampleCount) { sampleIndex ->
                val low = input.read()
                val high = input.read()
                require(low >= 0 && high >= 0) { "Narration WAV PCM data is truncated" }
                val sample = (low or (high shl 8)).toShort().toInt()
                val amplitude = abs(sample.toFloat()) / 32768f
                val bucket = (sampleIndex.toLong() * bucketCount / sampleCount).toInt().coerceAtMost(bucketCount - 1)
                peaks[bucket] = maxOf(peaks[bucket], amplitude)
            }
        }
        return peaks.toList()
    }

    private fun FileOutputStream.writeAscii(value: String) {
        write(value.toByteArray(Charsets.US_ASCII))
    }

    private fun FileOutputStream.writeIntLe(value: Int) {
        write(value and 0xff)
        write((value shr 8) and 0xff)
        write((value shr 16) and 0xff)
        write((value shr 24) and 0xff)
    }

    private fun FileOutputStream.writeShortLe(value: Int) {
        write(value and 0xff)
        write((value shr 8) and 0xff)
    }

    private const val PCM_FORMAT = 1
    private const val WAV_HEADER_BYTES = 44
    private const val DEFAULT_WAVEFORM_BUCKETS = 120
}

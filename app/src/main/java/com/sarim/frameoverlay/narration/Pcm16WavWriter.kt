package com.sarim.frameoverlay.narration

import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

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
}

package com.sarim.frameoverlay.narration

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Pcm16WavWriterTest {
    @Test
    fun writesMonoPcm16WaveHeaderAndSamples() {
        val file = File.createTempFile("sflip-kokoro", ".wav")
        try {
            Pcm16WavWriter.write(file, floatArrayOf(-1f, -0.5f, 0f, 0.5f, 1f), 24_000)
            val bytes = file.readBytes()
            assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
            assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
            assertEquals("fmt ", String(bytes, 12, 4, Charsets.US_ASCII))
            assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
            val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(24_000, header.getInt(24))
            assertEquals(16, header.getShort(34).toInt())
            assertEquals(10, header.getInt(40))
            assertEquals(54, bytes.size)
            assertTrue(header.getShort(44).toInt() < 0)
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsEmptyAudio() {
        val file = File.createTempFile("sflip-empty", ".wav")
        try {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                Pcm16WavWriter.write(file, floatArrayOf(), 24_000)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun readsDurationAndWaveformFromGeneratedWav() {
        val file = File.createTempFile("sflip-waveform", ".wav")
        try {
            Pcm16WavWriter.write(file, floatArrayOf(0.1f, 0.2f, 0.4f, 0.3f), 24_000)
            val metadata = Pcm16WavWriter.inspect(file)
            assertEquals(24_000, metadata.sampleRateHz)
            assertEquals(1, metadata.channels)
            assertEquals(16, metadata.bitsPerSample)
            assertEquals(8, metadata.dataBytes)
            assertEquals(166, metadata.durationMicros)
            val peaks = Pcm16WavWriter.readWaveformPeaks(file, bucketCount = 2)
            assertEquals(2, peaks.size)
            assertTrue(peaks[0] > 0.19f && peaks[0] < 0.21f)
            assertTrue(peaks[1] > 0.39f && peaks[1] < 0.41f)
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejectsTruncatedWaveData() {
        val file = File.createTempFile("sflip-truncated", ".wav")
        try {
            Pcm16WavWriter.write(file, floatArrayOf(0.2f, 0.3f), 24_000)
            file.writeBytes(file.readBytes().copyOf(45))
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                Pcm16WavWriter.inspect(file)
            }
        } finally {
            file.delete()
        }
    }

}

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
}

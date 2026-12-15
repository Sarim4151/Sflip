package com.sarim.frameoverlay.parser

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScriptBrainModelFileTest {
    @Test
    fun mixed48QwenModelIsCompatibleWithPinnedRuntime() {
        val profile = LocalScriptBrain.inspectModelFile(File("Qwen3.5-0.8B_mixed48_h1024.litertlm"))
        assertEquals("0.20.1", LocalScriptBrain.PINNED_LITERTLM_RUNTIME)
        assertEquals("0.20.0+", profile.requiredRuntime)
        assertEquals(LocalModelCompatibility.COMPATIBLE, profile.compatibility)
        assertTrue(profile.guidance.contains("text-only"))
    }

    @Test
    fun int8CpuFallbackRemainsCompatibleAfterRuntimeUpgrade() {
        val profile = LocalScriptBrain.inspectModelFile(File("Qwen3.5-0.8B_int8.litertlm"))
        assertEquals(LocalModelCompatibility.COMPATIBLE, profile.compatibility)
        assertEquals(LocalScriptBrain.PINNED_LITERTLM_RUNTIME, profile.requiredRuntime)
    }

    @Test
    fun acceptsCompleteLiteRtModelFile() {
        val file = File.createTempFile("sflip-model-", ".litertlm")
        try {
            file.writeBytes(ByteArray(10 * 1024 * 1024))
            LocalScriptBrain.validateModelFile(file)
            assertTrue(file.isFile)
        } finally {
            file.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsFilesWithWrongExtension() {
        val file = File.createTempFile("sflip-model-", ".bin")
        try {
            file.writeBytes(ByteArray(10 * 1024 * 1024))
            LocalScriptBrain.validateModelFile(file)
        } finally {
            file.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsIncompleteModelFiles() {
        val file = File.createTempFile("sflip-model-", ".litertlm")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3))
            LocalScriptBrain.validateModelFile(file)
        } finally {
            file.delete()
        }
    }
}

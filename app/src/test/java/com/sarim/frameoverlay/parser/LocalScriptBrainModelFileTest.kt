package com.sarim.frameoverlay.parser

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalScriptBrainModelFileTest {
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

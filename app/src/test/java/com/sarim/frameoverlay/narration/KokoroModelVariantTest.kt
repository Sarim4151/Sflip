package com.sarim.frameoverlay.narration

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KokoroModelVariantTest {
    @Test
    fun gpuVariantUsesPhoneOptimizedBundle() {
        val variant = KokoroModelVariant.GPU
        assertEquals("kokoro_int8_gpu_fp16.litertlm", variant.fileName)
        assertEquals(294_750_530L, variant.expectedBytes)
        assertNull(variant.expectedSha256)
    }

    @Test
    fun cpuFallbackUsesCpuCompatibleBundleAndPinnedChecksum() {
        val variant = KokoroModelVariant.CPU
        assertEquals("kokoro_int8_fp16.litertlm", variant.fileName)
        assertEquals(294_783_298L, variant.expectedBytes)
        assertEquals("e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1", variant.expectedSha256)
    }
}

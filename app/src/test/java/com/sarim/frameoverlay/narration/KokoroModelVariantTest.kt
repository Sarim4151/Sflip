package com.sarim.frameoverlay.narration

import org.junit.Assert.assertEquals
import org.junit.Test

class KokoroModelVariantTest {
    @Test
    fun gpuVariantUsesPhoneOptimizedBundle() {
        val variant = KokoroModelVariant.GPU
        assertEquals("kokoro_int8_gpu_fp16.litertlm", variant.fileName)
        assertEquals(294_750_530L, variant.expectedBytes)
        assertEquals("1ef178b127ec48c737daf17eabb4cea5f6b3ffbc510aced270fe5c267bbeac52", variant.expectedSha256)
        assertEquals(
            "https://huggingface.co/litert-community/Kokoro-82M/resolve/81e43a025bccabcbbd487f08bc3ebd65b5fc7295/kokoro_int8_gpu_fp16.litertlm",
            variant.url
        )
    }

    @Test
    fun cpuFallbackUsesCpuCompatibleBundleAndPinnedChecksum() {
        val variant = KokoroModelVariant.CPU
        assertEquals("kokoro_int8_fp16.litertlm", variant.fileName)
        assertEquals(294_783_298L, variant.expectedBytes)
        assertEquals("e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1", variant.expectedSha256)
        assertEquals(
            "https://huggingface.co/litert-community/Kokoro-82M/resolve/81e43a025bccabcbbd487f08bc3ebd65b5fc7295/kokoro_int8_fp16.litertlm",
            variant.url
        )
    }
}

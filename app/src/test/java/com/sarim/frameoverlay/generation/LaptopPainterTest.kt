package com.sarim.frameoverlay.generation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
class LaptopPainterTest {
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
    private var lastJob = ""
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val ok = ex.requestHeaders.getFirst("X-Sflip-Code") == "123456"
            val body = when {
                !ok -> "{\"error\":\"wrong pairing code\"}".toByteArray()
                ex.requestURI.path == "/health" -> "{\"painter\":\"fake GPU\"}".toByteArray()
                else -> { lastJob = String(ex.requestBody.readBytes()); png }
            }
            ex.sendResponseHeaders(if (ok) 200 else 403, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        start()
    }
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val address get() = "127.0.0.1:${server.address.port}"
    private val request = ArtworkGenerationRequest(ArtworkGenerationPurpose.ENVIRONMENT_LAYER, "a forest at dawn", 256, 128, seed = 5)

    @After fun stop() = server.stop(0)

    @Test
    fun laptopPaintsWhenPairedAndSaysSo() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "123456"))
        val result = LocalOnDeviceGenerationProvider(context).generate(request).getOrThrow()
        assertEquals("laptop: fake GPU", result.modelId)
        assertTrue(result.imageBytes.contentEquals(png))
        assertTrue(lastJob, lastJob.contains("a forest at dawn") && lastJob.contains("gouache") && lastJob.contains("\"width\":256"))
    }

    @Test
    fun wrongCodeOrNoLaptopIsReportedNotHidden() = runBlocking {
        LaptopPainter.save(context, LaptopPainter.Config(address, "000000"))
        val error = LocalOnDeviceGenerationProvider(context).generate(request).exceptionOrNull() as ArtworkGenerationException
        assertEquals(ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE, error.code)
        assertTrue(error.message!!, error.message!!.contains("wrong pairing code") && error.message!!.contains("No painting model installed"))
        LaptopPainter.save(context, null)
        val phoneOnly = LocalOnDeviceGenerationProvider(context).generate(request).exceptionOrNull()!!.message!!
        assertTrue(phoneOnly, !phoneOnly.contains("Laptop"))
    }
}

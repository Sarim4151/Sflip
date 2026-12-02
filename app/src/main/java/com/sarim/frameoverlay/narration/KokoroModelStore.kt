package com.sarim.frameoverlay.narration

import android.content.Context
import com.google.mediapipe.tasks.core.Delegate
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class KokoroModelVariant(
    val fileName: String,
    val url: String,
    val expectedBytes: Long,
    val delegate: Delegate,
    val expectedSha256: String
) {
    GPU(
        fileName = "kokoro_int8_gpu_fp16.litertlm",
        url = "https://huggingface.co/litert-community/Kokoro-82M/resolve/81e43a025bccabcbbd487f08bc3ebd65b5fc7295/kokoro_int8_gpu_fp16.litertlm",
        expectedBytes = 294_750_530L,
        delegate = Delegate.GPU,
        expectedSha256 = "1ef178b127ec48c737daf17eabb4cea5f6b3ffbc510aced270fe5c267bbeac52"
    ),
    CPU(
        fileName = "kokoro_int8_fp16.litertlm",
        url = "https://huggingface.co/litert-community/Kokoro-82M/resolve/81e43a025bccabcbbd487f08bc3ebd65b5fc7295/kokoro_int8_fp16.litertlm",
        expectedBytes = 294_783_298L,
        delegate = Delegate.CPU,
        expectedSha256 = "e7b931ee5d4b7104012a838c9eee240d19ea69cb3ca269041a3274f83dbb7fa1"
    )
}

data class KokoroDownloadProgress(val downloadedBytes: Long, val totalBytes: Long) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

/** Downloads only after explicit caller action. Inference itself is fully offline. */
class KokoroModelStore(context: Context) {
    private val modelDirectory = File(context.filesDir, "models/kokoro").apply { mkdirs() }

    fun installedModel(variant: KokoroModelVariant): File? {
        val file = File(modelDirectory, variant.fileName)
        if (!file.isFile || file.length() != variant.expectedBytes) return null
        val expectedHash = variant.expectedSha256
        if (expectedHash != null && file.sha256() != expectedHash) return null
        return file
    }

    suspend fun download(
        variant: KokoroModelVariant,
        onProgress: (KokoroDownloadProgress) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        installedModel(variant)?.let { return@withContext it }
        require(modelDirectory.usableSpace >= variant.expectedBytes + 32L * 1024L * 1024L) {
            "Not enough free storage for ${variant.fileName}"
        }

        val target = File(modelDirectory, variant.fileName)
        val partial = File(modelDirectory, variant.fileName + ".part")
        partial.delete()
        val connection = (URL(variant.url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 60_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Sflip-Android")
        }

        try {
            connection.connect()
            require(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "Model download failed with HTTP ${connection.responseCode}"
            }
            val responseLength = connection.contentLengthLong
            require(responseLength <= 0L || responseLength == variant.expectedBytes) {
                "Unexpected model size from server: $responseLength bytes"
            }

            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        require(downloaded <= variant.expectedBytes) { "Model download exceeded expected size" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        onProgress(KokoroDownloadProgress(downloaded, variant.expectedBytes))
                    }
                    output.fd.sync()
                }
            }

            require(downloaded == variant.expectedBytes) {
                "Incomplete model download: expected ${variant.expectedBytes}, received $downloaded bytes"
            }
            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            variant.expectedSha256?.let { expected ->
                require(actualHash.equals(expected, ignoreCase = true)) {
                    "Model SHA-256 mismatch; downloaded file rejected"
                }
            }

            if (target.exists()) target.delete()
            check(partial.renameTo(target)) { "Could not finalize downloaded model file" }
            File(modelDirectory, variant.fileName + ".sha256").writeText(actualHash)
            target
        } catch (error: Throwable) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

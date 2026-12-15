package com.sarim.frameoverlay.generation

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Client for tools/sflip_painter_server.py: the owner's laptop paints over home Wi-Fi (no cloud).
 * The phone still builds, animates and edits everything; only the painting runs on the laptop.
 */
object LaptopPainter {
    data class Config(val address: String, val code: String) {
        val baseUrl: String get() = if (address.startsWith("http")) address.trimEnd('/') else "http://${address.trim().trimEnd('/')}"
    }

    private const val PREFS = "sflip_laptop_painter"

    fun load(context: Context): Config? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val address = p.getString("address", null)?.takeIf { it.isNotBlank() } ?: return null
        return Config(address, p.getString("code", "").orEmpty())
    }

    fun save(context: Context, config: Config?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (config == null) clear() else putString("address", config.address.trim()).putString("code", config.code.trim())
        }.apply()
    }

    /** Returns the laptop painter's name, or throws with the reason it can't be used. */
    fun health(config: Config, timeoutMs: Int = 2_000): String {
        val conn = open(config, "/health", timeoutMs, timeoutMs)
        return conn.useResponse { JSONObject(String(it)).getString("painter") }
    }

    /** Pairing check line: painter, how firmly it keeps the pose, and whether the story reader is ready. */
    fun readiness(config: Config, timeoutMs: Int = 4_000): String {
        val conn = open(config, "/health", timeoutMs, timeoutMs)
        return conn.useResponse { bytes ->
            val j = JSONObject(String(bytes))
            listOfNotNull(
                j.getString("painter"),
                j.optString("pose_lock").takeIf { it.isNotEmpty() }?.let { "pose lock: $it" },
                j.optString("identity_lock").takeIf { it.isNotEmpty() }?.let { "look lock: $it" },
                j.optString("speed").takeIf { it.isNotEmpty() }?.let { "speed: $it" },
                j.optString("style").takeIf { it.isNotEmpty() }?.let { "style: $it" },
                j.optString("reader").takeIf { it.isNotEmpty() }?.let { "story reader: $it" },
            ).joinToString("; ")
        }
    }

    /** Paints one picture on the laptop and returns PNG bytes. */
    fun paint(
        config: Config, prompt: String, negative: String, seed: Int, width: Int, height: Int, steps: Int = 25,
        guidePng: ByteArray? = null, strength: Float = 0.55f, identity: String? = null,
    ): ByteArray {
        val conn = open(config, "/paint", 3_000, 180_000)
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        val job = JSONObject()
            .put("prompt", prompt).put("negative", negative).put("seed", seed)
            .put("width", width.coerceIn(64, 1024)).put("height", height.coerceIn(64, 1024)).put("steps", steps)
        // Guide sketch = this frame's pose drawn by Sflip's engine; the laptop repaints it.
        guidePng?.let { job.put("guide_png", android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)).put("strength", strength.toDouble()) }
        identity?.let { job.put("identity", it) }
        conn.outputStream.use { it.write(job.toString().toByteArray()) }
        val bytes = conn.useResponse { it }
        if (detectRasterImageMime(bytes) != "image/png") {
            throw ArtworkGenerationException(ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD, "Laptop painter did not return a PNG.")
        }
        return bytes
    }

    /**
     * What the laptop's story reader understood: the place, what each character looks like and, per character,
     * the drawable body it is closest to and its real height ([likes], for teaching new words).
     */
    class Brief(val scene: String, val cast: List<Pair<String, String>>, val reader: String, val likes: List<Like> = emptyList())
    class Like(val name: String, val like: String, val heightM: Float?)

    /**
     * Asks the laptop (Ollama) to read the story; throws with the reason when it can't. [bodies] are the words the
     * phone can draw: the reader picks the closest one for each character.
     */
    fun describe(config: Config, script: String, bodies: List<String> = emptyList()): Brief {
        val conn = open(config, "/describe", 3_000, 120_000)
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        val job = JSONObject().put("script", script.take(1500))
        if (bodies.isNotEmpty()) job.put("bodies", org.json.JSONArray(bodies))
        conn.outputStream.use { it.write(job.toString().toByteArray()) }
        return conn.useResponse { bytes ->
            val json = JSONObject(String(bytes))
            val people = (0 until (json.optJSONArray("characters")?.length() ?: 0)).map { json.getJSONArray("characters").getJSONObject(it) }
            Brief(
                scene = json.getString("scene"),
                cast = people.map { c -> c.getString("name") to c.optString("look") },
                reader = json.optString("reader", "laptop"),
                // Network data: keep only a plain lower-case body word and a real height (5 mm..500 m).
                likes = people.mapNotNull { c ->
                    val like = c.optString("like").trim().lowercase().takeIf { it.matches(Regex("[a-z][a-z -]{0,29}")) } ?: return@mapNotNull null
                    Like(c.getString("name"), like, c.optDouble("height_m").takeIf { it in 0.005..500.0 }?.toFloat())
                },
            )
        }
    }

    private fun open(config: Config, path: String, connectMs: Int, readMs: Int): HttpURLConnection =
        (URL(config.baseUrl + path).openConnection() as HttpURLConnection).apply {
            connectTimeout = connectMs
            readTimeout = readMs
            setRequestProperty("X-Sflip-Code", config.code)
        }

    private fun <T> HttpURLConnection.useResponse(read: (ByteArray) -> T): T = try {
        val status = responseCode
        if (status != 200) {
            val detail = errorStream?.use { String(it.readBytes()) }.orEmpty().take(300)
            val reason = if (status == 403) "wrong pairing code" else "HTTP $status $detail"
            throw ArtworkGenerationException(ArtworkGenerationErrorCode.HTTP_ERROR, "Laptop painter refused: $reason")
        }
        read(inputStream.use { it.readBytes() })
    } catch (e: ArtworkGenerationException) {
        throw e
    } catch (e: Exception) {
        throw ArtworkGenerationException(ArtworkGenerationErrorCode.NETWORK_ERROR, "Laptop painter not reachable at ${url.host}:${url.port}: ${e.message}", e)
    } finally {
        disconnect()
    }
}

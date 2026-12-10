package com.sarim.frameoverlay

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant

/**
 * Offline, bounded diagnostics for investigating script-to-native-animation failures.
 * Logs stay in app-private storage and are shared only when the user explicitly exports them.
 */
object SflipDiagnostics {
    private const val TAG = "SflipDiagnostics"
    private const val MAX_LOG_BYTES = 2L * 1024L * 1024L
    private const val MAX_ERROR_CHARS = 16_000
    private const val MAX_VALUE_CHARS = 4_000
    private const val MAX_MODEL_OUTPUT_CHARS = 250_000
    private val lock = Any()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var previousExceptionHandler: Thread.UncaughtExceptionHandler? = null

    fun install(context: Context) {
        appContext = context.applicationContext
        synchronized(lock) {
            if (previousExceptionHandler == null) {
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                previousExceptionHandler = previous
                Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                    log(
                        stage = "app",
                        event = "uncaught_exception",
                        details = mapOf("thread" to thread.name),
                        error = error,
                    )
                    previous?.uncaughtException(thread, error)
                }
            }
        }
        log("app", "diagnostics_initialized", mapOf("storage" to "app-private", "maxBytesPerFile" to MAX_LOG_BYTES))
    }

    fun log(
        stage: String,
        event: String,
        details: Map<String, Any?> = emptyMap(),
        error: Throwable? = null,
    ) {
        val context = appContext ?: return
        val record = JSONObject()
            .put("timestamp", Instant.now().toString())
            .put("elapsedRealtimeMs", SystemClock.elapsedRealtime())
            .put("thread", Thread.currentThread().name)
            .put("stage", stage)
            .put("event", event)
        val safeDetails = JSONObject()
        details.forEach { (key, value) ->
            val sensitive = listOf("password", "secret", "token", "apikey", "api_key", "authorization")
                .any { key.replace("-", "").lowercase().contains(it) }
            safeDetails.put(key, if (sensitive) "[REDACTED]" else if (key == "rawResponse" && value is String) value.take(MAX_MODEL_OUTPUT_CHARS) else safeValue(value))
        }
        record.put("details", safeDetails)
        if (error != null) {
            val writer = StringWriter()
            error.printStackTrace(PrintWriter(writer))
            record.put("errorType", error.javaClass.name)
            record.put("errorMessage", error.message ?: "")
            record.put("stackTrace", writer.toString().take(MAX_ERROR_CHARS))
        }
        val line = record.toString() + "\n"
        synchronized(lock) {
            runCatching {
                val directory = File(context.filesDir, "diagnostics").apply { mkdirs() }
                val current = File(directory, "sflip-diagnostics.jsonl")
                if (current.exists() && current.length() + line.toByteArray(Charsets.UTF_8).size > MAX_LOG_BYTES) {
                    val previous = File(directory, "sflip-diagnostics.previous.jsonl")
                    if (previous.exists()) previous.delete()
                    current.renameTo(previous)
                }
                FileOutputStream(current, true).bufferedWriter(Charsets.UTF_8).use { it.append(line) }
            }.onFailure { Log.e(TAG, "Could not persist diagnostic event: $stage/$event", it) }
        }
        if (error != null) Log.e(TAG, "$stage/$event: ${error.message}", error)
        else Log.i(TAG, "$stage/$event")
    }

    /** Stores the model's returned plan text so malformed JSON and schema mismatches are inspectable. */
    fun logModelOutput(raw: String) {
        log(
            stage = "planner",
            event = "model_output",
            details = mapOf(
                "responseChars" to raw.length,
                "responseTruncated" to (raw.length > MAX_MODEL_OUTPUT_CHARS),
                "rawResponse" to raw.take(MAX_MODEL_OUTPUT_CHARS),
            ),
        )
    }

    fun exportTo(context: Context, destination: Uri): Boolean = runCatching {
        val directory = File(context.applicationContext.filesDir, "diagnostics")
        val current = File(directory, "sflip-diagnostics.jsonl")
        val previous = File(directory, "sflip-diagnostics.previous.jsonl")
        val output = context.contentResolver.openOutputStream(destination)
            ?: error("Android could not open the selected export destination.")
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            writer.appendLine("Sflip diagnostic export")
            writer.appendLine("Created: ${Instant.now()}")
            writer.appendLine("Privacy: script text is not logged directly, but model output may echo parts of it. API credential-like fields are redacted. Review this export before sharing.")
            writer.appendLine()
            if (previous.isFile) {
                writer.appendLine("===== Previous log segment =====")
                previous.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach { writer.appendLine(it) } }
            }
            if (current.isFile) {
                writer.appendLine("===== Current log segment =====")
                current.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach { writer.appendLine(it) } }
            }
            if (!previous.isFile && !current.isFile) writer.appendLine("No diagnostic events have been recorded yet.")
        }
        true
    }.onFailure { log("diagnostics", "export_failed", error = it) }.getOrDefault(false)

    fun logFileBytes(context: Context): Long {
        val directory = File(context.applicationContext.filesDir, "diagnostics")
        return listOf("sflip-diagnostics.jsonl", "sflip-diagnostics.previous.jsonl")
            .sumOf { File(directory, it).length() }
    }

    private fun safeValue(value: Any?): Any? = when (value) {
        null -> JSONObject.NULL
        is Throwable -> value.message ?: value.javaClass.name
        is String -> value.take(MAX_VALUE_CHARS)
        is Number, is Boolean -> value
        is Map<*, *> -> JSONObject().apply {
            value.forEach { (key, item) ->
                if (key is String) put(key, safeValue(item))
            }
        }
        is Iterable<*> -> org.json.JSONArray().apply { value.forEach { put(safeValue(it)) } }
        else -> value.toString().take(MAX_VALUE_CHARS)
    }
}

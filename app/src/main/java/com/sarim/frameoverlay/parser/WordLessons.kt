package com.sarim.frameoverlay.parser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * System 1 knowledge store (first slice): what Sflip learned about story words.
 *
 * - A **miss** (word the parser refused) is only a note; it never changes a drawing.
 * - A **lesson** ("draw `word` like `like`", optional real height) comes from the user, or from the laptop's local AI
 *   story reader for a word the parser cannot draw. Either way it starts EXPERIMENTAL and can be undone.
 * - A lesson becomes **VERIFIED** after a story using it passes both quality checks (geometry + pixels).
 *   Failed stories never promote anything.
 * - Every change is a new **version** with its source; [rollback] returns to any earlier version.
 */
object WordLessons {
    enum class Status { EXPERIMENTAL, VERIFIED }

    /** Source of lessons the local AI proposed (laptop story reader). */
    const val AI_SOURCE = "laptop AI"
    data class Lesson(val word: String, val like: String, val status: Status, val source: String, val heightM: Float? = null)
    data class Change(val version: Int, val action: String, val word: String, val like: String?, val source: String, val atMillis: Long, val heightM: Float? = null)

    @Volatile var lessons: Map<String, Lesson> = emptyMap(); private set
    @Volatile var misses: Map<String, Int> = emptyMap(); private set
    @Volatile var history: List<Change> = emptyList(); private set
    val version: Int get() = history.lastOrNull()?.version ?: 0

    /** Word -> body word, as the parser uses it. */
    val aliases: Map<String, String> get() = lessons.mapValues { it.value.like }

    fun recordMiss(word: String) {
        val w = word.lowercase()
        if (w !in lessons) misses = misses + (w to (misses[w] ?: 0) + 1)
    }

    /**
     * Teach: [word] is drawn like the body the known word [like] gets (for example helicopter -> rocket),
     * [heightM] tall in real life when known (a size outside 5 mm..500 m is dropped).
     */
    fun approve(word: String, like: String, source: String = "user approved", heightM: Float? = null) {
        val w = word.trim().lowercase(); val l = like.trim().lowercase()
        require(w.matches(Regex("[a-z][a-z -]{0,30}")) && l.matches(Regex("[a-z][a-z -]{0,30}"))) { "Use plain words." }
        val h = heightM?.takeIf { it in 0.005f..500f }
        lessons = lessons + (w to Lesson(w, l, Status.EXPERIMENTAL, source, h))
        misses = misses - w
        log("approve", w, l, source, h)
    }

    fun forget(word: String) {
        val w = word.lowercase()
        if (lessons.remove(w)) log("forget", w, null, "user")
    }

    /** Called only after a story passed verification: lessons it used become VERIFIED. */
    fun recordVerifiedStory(script: String) {
        val lower = script.lowercase()
        lessons.values.filter { it.status == Status.EXPERIMENTAL && Regex("""\b${Regex.escape(it.word)}s?\b""").containsMatchIn(lower) }
            .forEach { l ->
                lessons = lessons + (l.word to l.copy(status = Status.VERIFIED))
                log("verified", l.word, l.like, "story passed quality checks")
            }
    }

    /** Undo every change after [target] version, rebuilding lessons from the history. */
    fun rollback(target: Int) {
        val kept = history.filter { it.version <= target }
        var rebuilt = emptyMap<String, Lesson>()
        kept.forEach { c ->
            rebuilt = when (c.action) {
                "approve" -> rebuilt + (c.word to Lesson(c.word, c.like!!, Status.EXPERIMENTAL, c.source, c.heightM))
                "verified" -> rebuilt[c.word]?.let { rebuilt + (c.word to it.copy(status = Status.VERIFIED)) } ?: rebuilt
                "forget" -> rebuilt - c.word
                else -> rebuilt
            }
        }
        lessons = rebuilt
        log("rollback", "v$target", null, "user")
    }

    fun reset() { lessons = emptyMap(); misses = emptyMap(); history = emptyList() }

    private fun Map<String, Lesson>.remove(w: String): Boolean = (w in this).also { if (it) lessons = this - w }

    private fun log(action: String, word: String, like: String?, source: String, heightM: Float? = null) {
        history = history + Change(version + 1, action, word, like, source, System.currentTimeMillis(), heightM)
    }

    private fun JSONObject.height(): Float? = optDouble("height_m").takeIf { !it.isNaN() }?.toFloat()

    private fun file(context: Context) = File(context.filesDir, "sflip_word_lessons.json")

    fun load(context: Context) {
        val f = file(context)
        if (!f.exists()) { reset(); return }
        runCatching {
            val o = JSONObject(f.readText())
            val ls = o.optJSONArray("lessons") ?: JSONArray()
            lessons = (0 until ls.length()).map { ls.getJSONObject(it) }.associate { j ->
                j.getString("word") to Lesson(j.getString("word"), j.getString("like"), Status.valueOf(j.getString("status")), j.optString("source"), j.height())
            }
            val m = o.optJSONObject("misses")
            misses = m?.keys()?.asSequence()?.associateWith { m.getInt(it) } ?: emptyMap()
            val h = o.optJSONArray("history") ?: JSONArray()
            history = (0 until h.length()).map { h.getJSONObject(it) }.map { j ->
                Change(j.getInt("version"), j.getString("action"), j.getString("word"), j.optString("like").ifEmpty { null }, j.optString("source"), j.optLong("at"), j.height())
            }
        }
    }

    fun save(context: Context) {
        // An AI lesson is written only once a story using it passed both checks: a failed story leaves no trace.
        val pending = lessons.values.filter { it.status == Status.EXPERIMENTAL && it.source.startsWith(AI_SOURCE) }.map { it.word }.toSet()
        val o = JSONObject()
            .put("lessons", JSONArray(lessons.values.filter { it.word !in pending }.map { JSONObject().put("word", it.word).put("like", it.like).put("status", it.status.name).put("source", it.source).putOpt("height_m", it.heightM?.toDouble()) }))
            .put("misses", JSONObject(misses))
            .put("history", JSONArray(history.filterNot { it.word in pending && it.source.startsWith(AI_SOURCE) }.map { JSONObject().put("version", it.version).put("action", it.action).put("word", it.word).put("like", it.like ?: "").put("source", it.source).put("at", it.atMillis).putOpt("height_m", it.heightM?.toDouble()) }))
        val f = file(context)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(f)
    }
}

package com.sarim.frameoverlay.parser

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * What Sflip learned from stories it could not draw. A miss is only a note; a word becomes drawable
 * only after someone approves "word looks like <known body word>" ([approve]). Misses never change drawings.
 */
object WordLessons {
    @Volatile var aliases: Map<String, String> = emptyMap(); private set
    @Volatile var misses: Map<String, Int> = emptyMap(); private set

    fun recordMiss(word: String) {
        val w = word.lowercase()
        if (w !in aliases) misses = misses + (w to (misses[w] ?: 0) + 1)
    }

    /** Teach: [word] is drawn like the body the known word [like] gets (for example zebra -> horse). */
    fun approve(word: String, like: String) {
        aliases = aliases + (word.lowercase() to like.lowercase())
        misses = misses - word.lowercase()
    }

    fun forget(word: String) { aliases = aliases - word.lowercase() }
    fun reset() { aliases = emptyMap(); misses = emptyMap() }

    private fun file(context: Context) = File(context.filesDir, "sflip_word_lessons.json")

    fun load(context: Context) {
        val f = file(context)
        if (!f.exists()) return
        runCatching {
            val o = JSONObject(f.readText())
            fun read(k: String) = o.optJSONObject(k)?.let { m -> m.keys().asSequence().associateWith { m.get(it) } } ?: emptyMap()
            aliases = read("aliases").mapValues { it.value.toString() }
            misses = read("misses").mapValues { (it.value as? Number)?.toInt() ?: 0 }
        }
    }

    fun save(context: Context) {
        val o = JSONObject().put("aliases", JSONObject(aliases)).put("misses", JSONObject(misses))
        file(context).writeText(o.toString())
    }
}

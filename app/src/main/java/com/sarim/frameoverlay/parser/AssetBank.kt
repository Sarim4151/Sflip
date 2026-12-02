package com.sarim.frameoverlay.parser

import android.content.Context
import android.graphics.PointF
import com.sarim.frameoverlay.model.CharacterSheet
import com.sarim.frameoverlay.model.ColorRole
import com.sarim.frameoverlay.model.EyeStyle
import com.sarim.frameoverlay.model.FillTarget
import com.sarim.frameoverlay.model.HairStyle
import com.sarim.frameoverlay.model.NormalizedStroke
import com.sarim.frameoverlay.model.OutfitStyle
import com.sarim.frameoverlay.model.PremadeVectorAsset
import com.sarim.frameoverlay.model.StrokeLayer
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent Premade Character & Vector Asset Bank.
 * Stores saved characters and imported SVG/JSON vector stamps in SharedPreferences
 * so they can be reused identically across any scene or copied across frames.
 */
object AssetBank {

    private const val PREFS_NAME = "premade_asset_bank_v1"
    private const val KEY_CHARACTERS = "saved_characters"
    private const val KEY_STAMPS = "saved_stamps"

    private val savedCharacters = linkedMapOf<String, CharacterSheet>()
    private val savedStamps = linkedMapOf<String, PremadeVectorAsset>()
    private var initialized = false
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        if (initialized) return
        initialized = true
        seedDefaultCharacters()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getString(KEY_CHARACTERS, null)?.let { loadCharactersJson(it) }
        prefs.getString(KEY_STAMPS, null)?.let { loadStampsJson(it) }
        syncToCharacterBible()
    }

    private fun seedDefaultCharacters() {
        listOf(
            CharacterSheet("kai", isFemale = false, hairStyle = HairStyle.SPIKY_BANGS, outfitStyle = OutfitStyle.HOODIE, eyeStyle = EyeStyle.STANDARD),
            CharacterSheet("aria", isFemale = true, hairStyle = HairStyle.LONG_FLOWING, outfitStyle = OutfitStyle.SCHOOL_UNIFORM, eyeStyle = EyeStyle.LARGE),
            CharacterSheet("sensei", isFemale = false, hairStyle = HairStyle.SIDE_PART, outfitStyle = OutfitStyle.TUNIC_CAPE, eyeStyle = EyeStyle.SHARP, hasCape = true),
            CharacterSheet("luna", isFemale = true, hairStyle = HairStyle.PONYTAIL, outfitStyle = OutfitStyle.TUNIC_CAPE, eyeStyle = EyeStyle.LARGE, hasCape = true)
        ).forEach { savedCharacters[it.id] = it }
    }

    fun getAllCharacters(): List<CharacterSheet> = savedCharacters.values.toList()
    fun getAllStamps(): List<PremadeVectorAsset> = savedStamps.values.toList()
    fun getStamp(id: String): PremadeVectorAsset? = savedStamps[id.lowercase()]

    fun autoSaveCharacter(sheet: CharacterSheet) {
        val id = sheet.id.lowercase()
        if (savedCharacters.containsKey(id)) return
        savedCharacters[id] = sheet.copy(id = id)
        appContext?.let { persist(it) }
    }

    fun autoSaveStamp(asset: PremadeVectorAsset) {
        val id = asset.id.lowercase()
        if (asset.strokes.isEmpty()) return
        savedStamps[id] = asset.copy(id = id)
        appContext?.let { persist(it) }
    }

    fun saveCharacter(context: Context, sheet: CharacterSheet) {
        savedCharacters[sheet.id.lowercase()] = sheet.copy(id = sheet.id.lowercase())
        CharacterBible.register(sheet)
        persist(context)
    }

    fun saveStamp(context: Context, asset: PremadeVectorAsset) {
        savedStamps[asset.id.lowercase()] = asset.copy(id = asset.id.lowercase())
        persist(context)
    }

    fun syncToCharacterBible() {
        savedCharacters.values.forEach { CharacterBible.register(it) }
    }

    private fun persist(context: Context) {
        val charsArr = JSONArray()
        savedCharacters.values.forEach { c ->
            charsArr.put(JSONObject().apply {
                put("id", c.id)
                put("isFemale", c.isFemale)
                put("hairStyle", c.hairStyle.name)
                put("outfitStyle", c.outfitStyle.name)
                put("eyeStyle", c.eyeStyle.name)
                put("hasCape", c.hasCape)
                put("headScale", c.headScale.toDouble())
                put("torsoWidthScale", c.torsoWidthScale.toDouble())
            })
        }

        val stampsArr = JSONArray()
        savedStamps.values.forEach { s ->
            stampsArr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("strokes", JSONArray().apply {
                    s.strokes.forEach { st ->
                        put(JSONObject().apply {
                            put("durationMs", st.durationMs)
                            put("points", JSONArray().apply {
                                st.points.forEach { p ->
                                    put(JSONObject().put("x", p.x.toDouble()).put("y", p.y.toDouble()))
                                }
                            })
                        })
                    }
                })
                put("fills", JSONArray().apply {
                    s.fills.forEach { f ->
                        put(JSONObject().put("x", f.point.x.toDouble()).put("y", f.point.y.toDouble()).put("colorRole", f.colorRole.name))
                    }
                })
            })
        }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_CHARACTERS, charsArr.toString())
            .putString(KEY_STAMPS, stampsArr.toString())
            .apply()
    }

    private fun loadCharactersJson(raw: String) {
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val sheet = CharacterSheet(
                    id = o.getString("id").lowercase(),
                    isFemale = o.optBoolean("isFemale", false),
                    hairStyle = runCatching { HairStyle.valueOf(o.getString("hairStyle")) }.getOrDefault(HairStyle.SPIKY_BANGS),
                    outfitStyle = runCatching { OutfitStyle.valueOf(o.getString("outfitStyle")) }.getOrDefault(OutfitStyle.TUNIC_CAPE),
                    eyeStyle = runCatching { EyeStyle.valueOf(o.getString("eyeStyle")) }.getOrDefault(EyeStyle.STANDARD),
                    hasCape = o.optBoolean("hasCape", false),
                    headScale = o.optDouble("headScale", 1.0).toFloat(),
                    torsoWidthScale = o.optDouble("torsoWidthScale", 1.0).toFloat()
                )
                savedCharacters[sheet.id] = sheet
            }
        }
    }

    private fun loadStampsJson(raw: String) {
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val strokes = mutableListOf<NormalizedStroke>()
                val sArr = o.optJSONArray("strokes") ?: JSONArray()
                for (j in 0 until sArr.length()) {
                    val so = sArr.getJSONObject(j)
                    val pArr = so.getJSONArray("points")
                    val pts = (0 until pArr.length()).map { k ->
                        val po = pArr.getJSONObject(k)
                        PointF(po.getDouble("x").toFloat(), po.getDouble("y").toFloat())
                    }
                    if (pts.size >= 2) strokes.add(NormalizedStroke(pts, so.optLong("durationMs", 180L), StrokeLayer.FOREGROUND))
                }
                val fills = mutableListOf<FillTarget>()
                val fArr = o.optJSONArray("fills") ?: JSONArray()
                for (j in 0 until fArr.length()) {
                    val fo = fArr.getJSONObject(j)
                    val role = runCatching { ColorRole.valueOf(fo.optString("colorRole", "CHARACTER")) }.getOrDefault(ColorRole.CHARACTER)
                    fills.add(FillTarget(PointF(fo.getDouble("x").toFloat(), fo.getDouble("y").toFloat()), StrokeLayer.FOREGROUND, role))
                }
                val asset = PremadeVectorAsset(o.getString("id").lowercase(), o.getString("name"), strokes, fills)
                savedStamps[asset.id] = asset
            }
        }
    }
}

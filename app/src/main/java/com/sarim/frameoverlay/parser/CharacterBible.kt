package com.sarim.frameoverlay.parser

import com.sarim.frameoverlay.model.CharacterSheet
import com.sarim.frameoverlay.model.EyeStyle
import com.sarim.frameoverlay.model.HairStyle
import com.sarim.frameoverlay.model.OutfitStyle
import org.json.JSONObject

object CharacterBible {

    private val registry = linkedMapOf<String, CharacterSheet>()

    fun clear() {
        registry.clear()
        AssetBank.syncToCharacterBible()
    }

    fun register(sheet: CharacterSheet) {
        registry[sheet.id.lowercase()] = sheet
        AssetBank.autoSaveCharacter(sheet)
    }

    fun loadFromJson(charactersObj: JSONObject?) {
        if (charactersObj == null) return
        val keys = charactersObj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val obj = charactersObj.getJSONObject(id)
            val isFemale = obj.optString("gender", "male").equals("female", ignoreCase = true)
            val hair = runCatching {
                HairStyle.valueOf(obj.optString("hairStyle", if (isFemale) "LONG_FLOWING" else "SPIKY_BANGS").uppercase())
            }.getOrDefault(if (isFemale) HairStyle.LONG_FLOWING else HairStyle.SPIKY_BANGS)
            val outfit = runCatching {
                OutfitStyle.valueOf(obj.optString("outfitStyle", if (isFemale) "SCHOOL_UNIFORM" else "TUNIC_CAPE").uppercase())
            }.getOrDefault(if (isFemale) OutfitStyle.SCHOOL_UNIFORM else OutfitStyle.TUNIC_CAPE)
            val eye = runCatching {
                EyeStyle.valueOf(obj.optString("eyeStyle", "STANDARD").uppercase())
            }.getOrDefault(EyeStyle.STANDARD)

            register(
                CharacterSheet(
                    id = id.lowercase(),
                    isFemale = isFemale,
                    hairStyle = hair,
                    outfitStyle = outfit,
                    eyeStyle = eye,
                    hasCape = obj.optBoolean("hasCape", false),
                    headScale = obj.optDouble("headScale", 1.0).toFloat().coerceIn(0.85f, 1.20f),
                    torsoWidthScale = obj.optDouble("torsoWidthScale", 1.0).toFloat().coerceIn(0.85f, 1.25f)
                )
            )
        }
    }

    fun resolveOrLock(characterId: String?, sceneText: String): CharacterSheet {
        val key = (characterId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() })
            ?: inferCharacterKey(sceneText)

        registry[key]?.let { return it }

        val isFemale = sceneText.contains("girl") || sceneText.contains("woman") ||
            sceneText.contains("princess") || sceneText.contains("aria") ||
            sceneText.contains("luna") || sceneText.contains("mage")
        val hasCape = sceneText.contains("cape") || sceneText.contains("cloak") ||
            sceneText.contains("warrior") || sceneText.contains("hero") || sceneText.contains("sensei")

        val created = CharacterSheet(
            id = key,
            isFemale = isFemale,
            hairStyle = when {
                sceneText.contains("ponytail") -> HairStyle.PONYTAIL
                sceneText.contains("bob") -> HairStyle.BOB_CUT
                isFemale -> HairStyle.LONG_FLOWING
                sceneText.contains("side") -> HairStyle.SIDE_PART
                else -> HairStyle.SPIKY_BANGS
            },
            outfitStyle = when {
                sceneText.contains("uniform") || sceneText.contains("school") -> OutfitStyle.SCHOOL_UNIFORM
                sceneText.contains("hoodie") -> OutfitStyle.HOODIE
                sceneText.contains("armor") -> OutfitStyle.ARMOR
                else -> OutfitStyle.TUNIC_CAPE
            },
            eyeStyle = when {
                sceneText.contains("angry") || hasCape -> EyeStyle.SHARP
                isFemale -> EyeStyle.LARGE
                else -> EyeStyle.STANDARD
            },
            hasCape = hasCape
        )
        registry[key] = created
        AssetBank.autoSaveCharacter(created)
        return created
    }

    fun buildConsistencyPromptSummary(): String {
        if (registry.isEmpty()) return "Keep character proportions, hair, outfit, and face identical across all frames."
        return buildString {
            appendLine("LOCKED CHARACTER SHEETS (DO NOT CHANGE DESIGN ACROSS FRAMES):")
            registry.values.forEach { c ->
                appendLine("- ${c.id}: gender=${if (c.isFemale) "female" else "male"}, hair=${c.hairStyle}, outfit=${c.outfitStyle}, eyes=${c.eyeStyle}, cape=${c.hasCape}, headScale=${c.headScale}")
            }
        }
    }

    private fun inferCharacterKey(text: String): String {
        for (id in registry.keys) {
            if (text.contains(id)) return id
        }
        return when {
            text.contains("aria") || text.contains("girl") || text.contains("princess") -> "aria"
            text.contains("luna") -> "luna"
            text.contains("sensei") -> "sensei"
            text.contains("kai") || text.contains("warrior") || text.contains("hero") -> "kai"
            else -> "main_character"
        }
    }
}

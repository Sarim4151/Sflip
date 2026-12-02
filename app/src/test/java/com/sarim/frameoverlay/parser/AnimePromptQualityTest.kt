package com.sarim.frameoverlay.parser

import org.junit.Assert.assertTrue
import org.junit.Test

class AnimePromptQualityTest {
    @Test
    fun promptRequiresStableCharacterIdentityAndSceneAssets() {
        val prompt = AiScriptClient.buildAnimePrompt("Aria walks through a rainy park", 24)
        assertTrue(prompt.contains("face shape, eye spacing"))
        assertTrue(prompt.contains("Preserve that exact design"))
        assertTrue(prompt.contains("Keep backgrounds, props and object identities fixed"))
    }

    @Test
    fun promptDirectsReadableMotionAndOrganicAnimeDrawing() {
        val prompt = AiScriptClient.buildAnimePrompt("A boy waves and speaks", 18)
        assertTrue(prompt.contains("anticipation, main action, follow-through and recovery"))
        assertTrue(prompt.contains("clean organic contours"))
        assertTrue(prompt.contains("small set of consistent mouth shapes"))
        assertTrue(prompt.contains("about 18 frames per scene"))
        assertTrue(prompt.contains("explicit 1-based layerIndex"))
        assertTrue(prompt.contains("1=Background, 2=Midground/props, 3=Character"))
    }

    @Test
    fun promptRejectsGeometricPlaceholderArtwork() {
        val prompt = AiScriptClient.buildAnimePrompt("A girl runs", 24)
        assertTrue(prompt.contains("Avoid boxy torsos, stick limbs"))
        assertTrue(prompt.contains("Do not replace a detailed subject with one outline polygon"))
    }
}
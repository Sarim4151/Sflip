package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.sarim.frameoverlay.model.AnimationMethod
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = KinetiFrameApplication::class)
class CharacterAndEnvironmentPhaseBTest {

    private fun testContext(): Context = RuntimeEnvironment.getApplication()

    private fun multiColorPng(primary: Int, secondary: Int, accent: Int): ByteArray {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(primary)
        val p = Paint()
        p.color = secondary
        c.drawRect(0f, 32f, 64f, 64f, p)
        p.color = accent
        c.drawRect(16f, 16f, 48f, 48f, p)
        return try {
            ByteArrayOutputStream().use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun geminiImageJson(pngBytes: ByteArray): String = JSONObject().put(
        "candidates",
        JSONArray().put(
            JSONObject().put(
                "content",
                JSONObject().put(
                    "parts",
                    JSONArray().put(
                        JSONObject().put(
                            "inlineData",
                            JSONObject()
                                .put("mimeType", "image/png")
                                .put("data", Base64.encodeToString(pngBytes, Base64.NO_WRAP)),
                        ),
                    ),
                ),
            ),
        ),
    ).toString()

    @Test
    fun characterPipelineUsesReferenceConditioningExtractsPalettePersistsAndRegeneratesSingleSheet() = runBlocking {
        val context = testContext()
        val consent = SharedPrefsGenerationConsentStore(context)
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_GEMINI, consented = true, allowReferenceImageUpload = true)

        val frontPng = multiColorPng(Color.rgb(240, 236, 224), Color.rgb(42, 108, 212), Color.rgb(28, 30, 36))
        val otherPng = multiColorPng(Color.rgb(236, 232, 220), Color.rgb(46, 112, 210), Color.rgb(30, 32, 38))
        val regenExpressionPng = multiColorPng(Color.rgb(250, 210, 180), Color.rgb(60, 120, 220), Color.rgb(20, 20, 28))

        val requestBodies = mutableListOf<String>()
        var callIndex = 0
        val provider = CloudGeminiImageProvider(
            apiKeyProvider = { "AIzaSyPhaseBCharacterTestKey12345" },
            consentPolicy = consent,
            transport = JsonHttpTransport { _, _, body ->
                requestBodies.add(body)
                val bytes = when (callIndex++) {
                    0 -> frontPng
                    6 -> regenExpressionPng
                    else -> otherPng
                }
                HttpPostResponse(200, geminiImageJson(bytes))
            },
        )

        val sandboxRoot = File(context.cacheDir, "phase-b-char-${System.nanoTime()}")
        val router = ArtworkGenerationRouter(File(sandboxRoot, "cache"), listOf(provider))
        val store = CharacterIdentityStore(File(sandboxRoot, "assets"))

        val spec = CharacterDesignSpec(
            id = "young-scientist",
            name = "Ren",
            ageRange = "early 20s",
            hair = "messy black hair with loose bangs",
            facialFeatures = "bright expressive dark eyes, slender brows",
            clothing = "off-white lab coat over a cobalt blue shirt and dark trousers",
            personality = "curious, gentle, easily amazed by discovery",
            expressions = listOf("neutral", "curious", "surprised", "gentle smile"),
            intendedActions = listOf("walking", "kneeling", "examining", "gently touching flower"),
        )

        val record = CharacterCreationPipeline.createCharacter(
            spec = spec,
            providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
            router = router,
            store = store,
            includeBackView = false,
            stageSizePx = 512,
        ).getOrThrow()

        // 6 sheets: FRONT, 3/4, SIDE, EXPRESSION, MOUTH, POSE
        assertEquals(6, record.assets.size)
        assertEquals(6, requestBodies.size)
        assertFalse("Front view should not attach prior reference images", requestBodies[0].contains("inlineData"))
        for (i in 1 until 6) {
            assertTrue("Sheet #$i must be reference-conditioned on front view", requestBodies[i].contains("inlineData"))
        }

        // Measured palette swatches extracted from real front-view pixels
        assertTrue("Expected extracted dominant palette swatches", record.paletteSwatches.size >= 3)
        // Human review flag must always default to false
        assertTrue(record.assets.values.all { !it.approvedByHuman })

        // Persistence roundtrip + reference image SHA-256 verification
        val reloaded = store.load("young-scientist")
        assertNotNull(reloaded)
        assertEquals(record.assets.keys, reloaded!!.assets.keys)
        val refs = store.loadReferenceImages("young-scientist")
        assertEquals(3, refs.size)
        assertEquals(sha256Hex(frontPng), refs.first().sha256)

        // Plugs cleanly into AnimationProductionPlan
        val subjectPlan = reloaded.toAnimationSubjectPlan(AnimationMethod.FRAME_BY_FRAME)
        assertEquals("young-scientist", subjectPlan.id)
        assertEquals(6, subjectPlan.approvedModelSheetAssetIds.size)
        assertEquals(6, reloaded.toAnimationAssetPlans().size)

        // Regenerating one sheet updates only that sheet and preserves all others
        val oldFrontSha = reloaded.assets[CharacterSheetKind.FRONT_VIEW]!!.sha256
        val oldExprSha = reloaded.assets[CharacterSheetKind.EXPRESSION_SHEET]!!.sha256
        val afterRegen = CharacterCreationPipeline.regenerateSheet(
            characterId = "young-scientist",
            sheetKind = CharacterSheetKind.EXPRESSION_SHEET,
            providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
            router = router,
            store = store,
            stageSizePx = 512,
            extraDirection = "Make the surprised eyes wider and more luminous",
        ).getOrThrow()
        assertEquals(oldFrontSha, afterRegen.assets[CharacterSheetKind.FRONT_VIEW]!!.sha256)
        assertNotEquals(oldExprSha, afterRegen.assets[CharacterSheetKind.EXPRESSION_SHEET]!!.sha256)
        assertEquals(sha256Hex(regenExpressionPng), afterRegen.assets[CharacterSheetKind.EXPRESSION_SHEET]!!.sha256)
    }

    @Test
    fun environmentPipelineGeneratesSeparatedLayersAndPropsWithStyleAnchor() = runBlocking {
        val context = testContext()
        val consent = SharedPrefsGenerationConsentStore(context)
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_GEMINI, consented = true, allowReferenceImageUpload = true)

        val skyPng = multiColorPng(Color.rgb(18, 28, 68), Color.rgb(34, 62, 98), Color.rgb(70, 140, 175))
        val layerPng = multiColorPng(Color.rgb(22, 68, 44), Color.rgb(36, 98, 60), Color.rgb(120, 220, 210))
        val propPng = multiColorPng(Color.rgb(40, 180, 240), Color.rgb(140, 240, 255), Color.rgb(255, 250, 200))

        val requestBodies = mutableListOf<String>()
        var idx = 0
        val provider = CloudGeminiImageProvider(
            apiKeyProvider = { "AIzaSyPhaseBEnvTestKey123456789" },
            consentPolicy = consent,
            transport = JsonHttpTransport { _, _, body ->
                requestBodies.add(body)
                val bytes = when (idx++) {
                    0 -> skyPng
                    4 -> propPng
                    else -> layerPng
                }
                HttpPostResponse(200, geminiImageJson(bytes))
            },
        )

        val sandboxRoot = File(context.cacheDir, "phase-b-env-${System.nanoTime()}")
        val router = ArtworkGenerationRouter(File(sandboxRoot, "cache"), listOf(provider))
        val store = EnvironmentLibraryStore(File(sandboxRoot, "assets"))

        val envSpec = EnvironmentDesignSpec(
            id = "magical-forest",
            name = "Bioluminescent Forest Clearing",
            layers = listOf(
                EnvironmentLayerSpec("sky", "Twilight Sky", EnvironmentLayerRole.SKY, 0, "Deep twilight canopy sky with drifting wisps", false, EnvironmentMotionType.CLOUD_DRIFT),
                EnvironmentLayerSpec("trees", "Ancient Trees", EnvironmentLayerRole.TREES_FOLIAGE, 1, "Tall mossy trees with softly swaying leaves", true, EnvironmentMotionType.WIND_SWAY),
                EnvironmentLayerSpec("ground", "Mossy Forest Floor", EnvironmentLayerRole.GROUND, 2, "Soft mossy clearing path", true, EnvironmentMotionType.STATIC),
                EnvironmentLayerSpec("atmo", "Floating Spores", EnvironmentLayerRole.LIGHTING_ATMOSPHERE, 3, "Glowing pollen particles and dappled light", true, EnvironmentMotionType.PARTICLE_FLOAT),
            ),
            props = listOf(
                PropSpec("glowing-flower", "Glowing Crystal Flower", "Luminous cyan-gold blossom pulsing gently in the clearing", interactive = true, motionType = EnvironmentMotionType.LIGHT_PULSE),
            ),
        )

        val kit = EnvironmentCreationPipeline.createEnvironment(
            spec = envSpec,
            providerKind = ArtworkGenerationProviderKind.CLOUD_GEMINI,
            router = router,
            store = store,
            widthPx = 640,
            heightPx = 360,
            propSizePx = 256,
        ).getOrThrow()

        assertEquals(4, kit.layerAssets.size)
        assertEquals(1, kit.propAssets.size)
        assertEquals(5, requestBodies.size)
        assertFalse("Establishing sky layer starts without style reference", requestBodies[0].contains("inlineData"))
        for (i in 1 until 5) {
            assertTrue("Layer/prop #$i must attach establishing sky as style anchor", requestBodies[i].contains("inlineData"))
        }

        val reloaded = store.load("magical-forest")
        assertNotNull(reloaded)
        assertEquals(4, reloaded!!.toAnimationLayerPlans().size)
        assertEquals(5, reloaded.toAnimationAssetPlans().size)
        assertNotNull(store.loadStyleReferenceImage("magical-forest"))
    }
}

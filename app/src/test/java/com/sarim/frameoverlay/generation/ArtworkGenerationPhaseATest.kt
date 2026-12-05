package com.sarim.frameoverlay.generation

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.donnclab.kinetiframe.KinetiFrameApplication
import com.sarim.frameoverlay.parser.AiScriptClient
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = KinetiFrameApplication::class)
class ArtworkGenerationPhaseATest {

    private fun testContext(): Context = ApplicationProvider.getApplicationContext()

    private fun samplePngBytes(color: Int = Color.rgb(64, 140, 220)): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return try {
            ByteArrayOutputStream().use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    private fun testAesGcmCipher(): SecretCipher = object : SecretCipher {
        private val key = SecretKeySpec(ByteArray(32) { (it + 7).toByte() }, "AES")
        override fun encrypt(plaintext: ByteArray): ByteArray {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val enc = cipher.doFinal(plaintext)
            return ByteArray(1 + iv.size + enc.size).apply {
                this[0] = iv.size.toByte()
                System.arraycopy(iv, 0, this, 1, iv.size)
                System.arraycopy(enc, 0, this, 1 + iv.size, enc.size)
            }
        }

        override fun decrypt(ciphertext: ByteArray): ByteArray {
            val ivLen = ciphertext[0].toInt() and 0xFF
            val iv = ciphertext.copyOfRange(1, 1 + ivLen)
            val body = ciphertext.copyOfRange(1 + ivLen, ciphertext.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            return cipher.doFinal(body)
        }
    }

    @Test
    fun geminiProviderUsesHeaderNeverQueryParamEnforcesConsentAndAttachesReferences() = runBlocking {
        val context = testContext()
        val consent = SharedPrefsGenerationConsentStore(context)
        consent.revokeAll()
        val secretKey = "AIzaSyTestSecretKeyValue1234567890"
        val png = samplePngBytes(Color.rgb(42, 98, 210))
        val refBytes = samplePngBytes(Color.rgb(210, 80, 90))

        var capturedUrl: String? = null
        var capturedHeaders: Map<String, String> = emptyMap()
        var capturedBody: String? = null

        val transport = JsonHttpTransport { url, headers, body ->
            capturedUrl = url
            capturedHeaders = headers
            capturedBody = body
            val resp = JSONObject().put(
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
                                        .put("data", Base64.encodeToString(png, Base64.NO_WRAP)),
                                ),
                            ),
                        ),
                    ),
                ),
            )
            HttpPostResponse(200, resp.toString())
        }

        val provider = CloudGeminiImageProvider(
            apiKeyProvider = { secretKey },
            consentPolicy = consent,
            transport = transport,
        )
        val reqWithRef = ArtworkGenerationRequest(
            purpose = ArtworkGenerationPurpose.CHARACTER_POSE_REFERENCE,
            prompt = "Young anime scientist kneeling beside a glowing blue forest flower",
            widthPx = 512,
            heightPx = 512,
            referenceImages = listOf(ArtworkReferenceImage("character-sheet", "image/png", refBytes)),
        )

        // 1. Fails closed when cloud consent has not been granted.
        val unconsented = provider.generate(reqWithRef)
        assertTrue(unconsented.isFailure)
        assertEquals(
            ArtworkGenerationErrorCode.CONSENT_REQUIRED,
            (unconsented.exceptionOrNull() as ArtworkGenerationException).code,
        )

        // 2. Fails closed when prompt consent is granted but reference-image upload consent is not.
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_GEMINI, consented = true, allowReferenceImageUpload = false)
        val noRefConsent = provider.generate(reqWithRef)
        assertTrue(noRefConsent.isFailure)
        assertEquals(
            ArtworkGenerationErrorCode.REFERENCE_UPLOAD_CONSENT_REQUIRED,
            (noRefConsent.exceptionOrNull() as ArtworkGenerationException).code,
        )

        // 3. Succeeds when full consent is granted; key is in header only and reference image is attached.
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_GEMINI, consented = true, allowReferenceImageUpload = true)
        val ok = provider.generate(reqWithRef).getOrThrow()
        assertFalse("Gemini URL must never contain API key query param", capturedUrl!!.contains("key="))
        assertFalse("Gemini URL must never leak key", capturedUrl!!.contains(secretKey))
        assertEquals(secretKey, capturedHeaders["x-goog-api-key"])
        assertTrue("Inline reference image must be serialized in request", capturedBody!!.contains("inlineData"))
        assertEquals("image/png", ok.mimeType)
        assertEquals(sha256Hex(png), ok.sha256)
        assertTrue(ok.aiDisclosure.contains("Gemini"))
    }

    @Test
    fun providersScrubLeakedSecretsFromHttpErrorsAndRejectCorruptPayloads() = runBlocking {
        val context = testContext()
        val consent = SharedPrefsGenerationConsentStore(context)
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_OPENAI, consented = true, allowReferenceImageUpload = false)
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_OPENROUTER, consented = true, allowReferenceImageUpload = true)

        val openAiKey = "sk-test-secret-openai-9988776655"
        val errorProvider = CloudOpenAiImageProvider(
            apiKeyProvider = { openAiKey },
            consentPolicy = consent,
            transport = JsonHttpTransport { _, _, _ ->
                HttpPostResponse(401, "Unauthorized for Bearer $openAiKey and ?key=AIzaSyLeakedToken1234567890")
            },
        )
        val err = errorProvider.generate(
            ArtworkGenerationRequest(
                purpose = ArtworkGenerationPurpose.CHARACTER_REFERENCE_SHEET,
                prompt = "Young anime scientist front/side/3/4 turnaround sheet",
                widthPx = 512,
                heightPx = 512,
            ),
        ).exceptionOrNull() as ArtworkGenerationException
        assertEquals(ArtworkGenerationErrorCode.HTTP_ERROR, err.code)
        assertFalse("Error message must not contain OpenAI key", err.message!!.contains(openAiKey))
        assertFalse("Error message must not contain leaked Gemini token", err.message!!.contains("AIzaSyLeakedToken"))
        assertTrue(err.message!!.contains("[REDACTED]"))

        // OpenRouter returning non-image bytes must fail closed with INVALID_IMAGE_PAYLOAD.
        val corruptProvider = CloudOpenRouterImageProvider(
            apiKeyProvider = { "sk-or-v1-testkey1234567890" },
            consentPolicy = consent,
            transport = JsonHttpTransport { _, _, _ ->
                val badB64 = Base64.encodeToString("not-a-png-at-all".toByteArray(), Base64.NO_WRAP)
                val body = JSONObject().put(
                    "choices",
                    JSONArray().put(
                        JSONObject().put(
                            "message",
                            JSONObject().put(
                                "images",
                                JSONArray().put(
                                    JSONObject().put(
                                        "image_url",
                                        JSONObject().put("url", "data:image/png;base64,$badB64"),
                                    ),
                                ),
                            ),
                        ),
                    ),
                )
                HttpPostResponse(200, body.toString())
            },
        )
        val badResult = corruptProvider.generate(
            ArtworkGenerationRequest(
                purpose = ArtworkGenerationPurpose.PROP_ASSET,
                prompt = "Glowing blue forest flower prop",
                widthPx = 256,
                heightPx = 256,
            ),
        )
        assertTrue(badResult.isFailure)
        assertEquals(
            ArtworkGenerationErrorCode.INVALID_IMAGE_PAYLOAD,
            (badResult.exceptionOrNull() as ArtworkGenerationException).code,
        )
    }

    @Test
    fun routerCachesVerifiedProvenanceAndLocalProviderFailsHonestly() = runBlocking {
        val context = testContext()
        val cacheDir = File(context.cacheDir, "router-test-${System.nanoTime()}")
        var networkCalls = 0
        val png = samplePngBytes(Color.rgb(90, 200, 140))
        val consent = SharedPrefsGenerationConsentStore(context)
        consent.setConsent(ArtworkGenerationProviderKind.CLOUD_OPENAI, consented = true, allowReferenceImageUpload = false)

        val openAi = CloudOpenAiImageProvider(
            apiKeyProvider = { "sk-test-cache-key-11223344" },
            consentPolicy = consent,
            transport = JsonHttpTransport { _, _, _ ->
                networkCalls++
                val body = JSONObject().put(
                    "data",
                    JSONArray().put(JSONObject().put("b64_json", Base64.encodeToString(png, Base64.NO_WRAP))),
                )
                HttpPostResponse(200, body.toString())
            },
        )
        val router = ArtworkGenerationRouter(
            cacheRoot = cacheDir,
            providers = listOf(openAi, LocalOnDeviceGenerationProvider(), ProceduralAtmosphereProvider()),
        )
        val req = ArtworkGenerationRequest(
            purpose = ArtworkGenerationPurpose.ENVIRONMENT_LAYER,
            prompt = "Magical twilight forest sky backdrop",
            widthPx = 256,
            heightPx = 256,
        )

        val first = router.generate(ArtworkGenerationProviderKind.CLOUD_OPENAI, req).getOrThrow()
        val second = router.generate(ArtworkGenerationProviderKind.CLOUD_OPENAI, req).getOrThrow()
        assertEquals(1, networkCalls)
        assertFalse(first.cached)
        assertTrue(second.cached)
        assertEquals(first.sha256, second.sha256)

        val local = router.generate(ArtworkGenerationProviderKind.LOCAL_ON_DEVICE, req)
        assertTrue(local.isFailure)
        assertEquals(
            ArtworkGenerationErrorCode.LOCAL_RUNTIME_UNAVAILABLE,
            (local.exceptionOrNull() as ArtworkGenerationException).code,
        )

        val procedural = router.generate(ArtworkGenerationProviderKind.PROCEDURAL_RASTER, req).getOrThrow()
        assertEquals("image/png", procedural.mimeType)
        assertEquals(ArtworkGenerationProviderKind.PROCEDURAL_RASTER, procedural.providerKind)
    }

    @Test
    fun apiKeyVaultEncryptsOnDiskAndAiScriptClientOmitsQueryParamKey() {
        val context = testContext()
        val prefs = context.getSharedPreferences("vault-test-${System.nanoTime()}", Context.MODE_PRIVATE)
        val vault = ApiKeyVault(prefs, cipher = testAesGcmCipher())
        val rawKey = "AIzaSyVaultTestKey9876543210"

        vault.saveApiKey(ArtworkGenerationProviderKind.CLOUD_GEMINI, rawKey)
        assertTrue(vault.hasApiKey(ArtworkGenerationProviderKind.CLOUD_GEMINI))
        assertEquals(rawKey, vault.getApiKey(ArtworkGenerationProviderKind.CLOUD_GEMINI))

        val storedValue = prefs.all.values.single().toString()
        assertNotEquals("Stored preference must not be plaintext", rawKey, storedValue)
        assertFalse("Stored preference must not contain raw key", storedValue.contains(rawKey))

        vault.clearApiKey(ArtworkGenerationProviderKind.CLOUD_GEMINI)
        assertNull(vault.getApiKey(ArtworkGenerationProviderKind.CLOUD_GEMINI))

        val endpoint = AiScriptClient.buildGeminiEndpointUrl("gemini-2.5-flash")
        assertFalse("AiScriptClient Gemini URL must never embed ?key=", endpoint.contains("?key="))
    }
}

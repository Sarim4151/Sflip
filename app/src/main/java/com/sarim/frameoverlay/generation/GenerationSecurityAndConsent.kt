package com.sarim.frameoverlay.generation

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Redacts API keys and bearer tokens from diagnostic or HTTP error strings before surfacing
 * them to UI, checkpoints, or logs.
 */
object AiSecretScrubber {
    private val TOKEN_PATTERNS = listOf(
        Regex("""AIza[0-9A-Za-z_\-]{16,}"""),
        Regex("""sk-[A-Za-z0-9_\-]{12,}"""),
        Regex("""sk-or-v1-[A-Za-z0-9_\-]{12,}"""),
        Regex("""(?i)(Bearer\s+)[A-Za-z0-9._\-]{8,}"""),
        Regex("""(?i)([?&]key=)[^&\s]+"""),
    )

    fun scrub(text: String, knownSecrets: Iterable<String> = emptyList()): String {
        var result = text
        knownSecrets.forEach { secret ->
            val trimmed = secret.trim()
            if (trimmed.length >= 6) {
                result = result.replace(trimmed, "[REDACTED]")
            }
        }
        TOKEN_PATTERNS.forEach { regex ->
            result = when (regex.pattern) {
                """(?i)(Bearer\s+)[A-Za-z0-9._\-]{8,}""" -> regex.replace(result, "$1[REDACTED]")
                """(?i)([?&]key=)[^&\s]+""" -> regex.replace(result, "$1[REDACTED]")
                else -> regex.replace(result, "[REDACTED]")
            }
        }
        return result
    }
}

/**
 * Explicit user consent record for cloud artwork generation.
 * Cloud providers must fail closed unless [consented] is true, and must also require
 * [allowReferenceImageUpload] whenever reference images are attached to a request.
 */
data class CloudGenerationConsent(
    val providerKind: ArtworkGenerationProviderKind,
    val consented: Boolean,
    val allowReferenceImageUpload: Boolean,
    val consentedAtEpochMs: Long = 0L,
)

interface GenerationConsentPolicy {
    fun getConsent(providerKind: ArtworkGenerationProviderKind): CloudGenerationConsent
    fun setConsent(
        providerKind: ArtworkGenerationProviderKind,
        consented: Boolean,
        allowReferenceImageUpload: Boolean,
    )
    fun revokeAll()
}

class SharedPrefsGenerationConsentStore(
    private val prefs: SharedPreferences,
) : GenerationConsentPolicy {

    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    override fun getConsent(providerKind: ArtworkGenerationProviderKind): CloudGenerationConsent {
        val prefix = providerKind.name
        return CloudGenerationConsent(
            providerKind = providerKind,
            consented = prefs.getBoolean("${prefix}_consented", false),
            allowReferenceImageUpload = prefs.getBoolean("${prefix}_ref_upload", false),
            consentedAtEpochMs = prefs.getLong("${prefix}_at", 0L),
        )
    }

    override fun setConsent(
        providerKind: ArtworkGenerationProviderKind,
        consented: Boolean,
        allowReferenceImageUpload: Boolean,
    ) {
        val prefix = providerKind.name
        prefs.edit()
            .putBoolean("${prefix}_consented", consented)
            .putBoolean("${prefix}_ref_upload", consented && allowReferenceImageUpload)
            .putLong("${prefix}_at", if (consented) System.currentTimeMillis() else 0L)
            .apply()
    }

    override fun revokeAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "sflip_ai_generation_consent"
    }
}

/**
 * Encryption backend for [ApiKeyVault]. Production uses [AndroidKeystoreSecretCipher];
 * unit tests may supply a deterministic AES-GCM cipher when AndroidKeyStore is absent on JVM.
 */
interface SecretCipher {
    fun encrypt(plaintext: ByteArray): ByteArray
    fun decrypt(ciphertext: ByteArray): ByteArray
}

class AndroidKeystoreSecretCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : SecretCipher {

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun encrypt(plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plaintext)
        return ByteArray(1 + iv.size + encrypted.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(encrypted, 0, this, 1 + iv.size, encrypted.size)
        }
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > 2) { "Corrupted encrypted payload." }
        val ivLen = ciphertext[0].toInt() and 0xFF
        require(ivLen in 12..16 && ciphertext.size > 1 + ivLen) { "Invalid IV length." }
        val iv = ciphertext.copyOfRange(1, 1 + ivLen)
        val body = ciphertext.copyOfRange(1 + ivLen, ciphertext.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(body)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "sflip_api_key_vault_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/**
 * Encrypted per-provider API key storage backed by app-private SharedPreferences + [SecretCipher].
 * Never writes plaintext keys to disk or logs.
 */
class ApiKeyVault(
    private val prefs: SharedPreferences,
    private val cipher: SecretCipher = AndroidKeystoreSecretCipher(),
) {
    constructor(context: Context, cipher: SecretCipher = AndroidKeystoreSecretCipher()) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        cipher,
    )

    fun saveApiKey(providerKind: ArtworkGenerationProviderKind, apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            clearApiKey(providerKind)
            return
        }
        val encrypted = cipher.encrypt(trimmed.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        prefs.edit().putString(keyFor(providerKind), encoded).apply()
    }

    fun getApiKey(providerKind: ArtworkGenerationProviderKind): String? {
        val encoded = prefs.getString(keyFor(providerKind), null) ?: return null
        return runCatching {
            val raw = Base64.decode(encoded, Base64.NO_WRAP)
            String(cipher.decrypt(raw), Charsets.UTF_8).trim().ifEmpty { null }
        }.getOrNull()
    }

    fun hasApiKey(providerKind: ArtworkGenerationProviderKind): Boolean =
        !getApiKey(providerKind).isNullOrBlank()

    fun clearApiKey(providerKind: ArtworkGenerationProviderKind) {
        prefs.edit().remove(keyFor(providerKind)).apply()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun keyFor(providerKind: ArtworkGenerationProviderKind): String = "enc_key_${providerKind.name}"

    companion object {
        private const val PREFS_NAME = "sflip_api_key_vault"
    }
}

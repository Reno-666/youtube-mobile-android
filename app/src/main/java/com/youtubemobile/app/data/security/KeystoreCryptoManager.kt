package com.youtubemobile.app.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.youtubemobile.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hardware-backed Android Keystore AES-256-GCM credential vault.
 * Never stores plaintext OAuth tokens, passwords, or user-entered API keys on disk.
 */
@Singleton
class KeystoreCryptoManager @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val buffer = ByteBuffer.allocate(1 + iv.size + cipherBytes.size)
        buffer.put(iv.size.toByte())
        buffer.put(iv)
        buffer.put(cipherBytes)
        return Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
    }

    fun decrypt(encoded: String?): String? {
        if (encoded.isNullOrBlank()) return null
        return runCatching {
            val raw = Base64.decode(encoded, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(raw)
            val ivLength = buffer.get().toInt() and 0xFF
            require(ivLength in 12..16) { "Invalid GCM IV size" }
            val iv = ByteArray(ivLength)
            buffer.get(iv)
            val cipherBytes = ByteArray(buffer.remaining())
            buffer.get(cipherBytes)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateSecretKey(),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrNull()
    }

    fun saveOAuthToken(email: String, accessToken: String, expiryEpochMs: Long) {
        val key = tokenKey(email)
        prefs.edit()
            .putString(key, encrypt(accessToken))
            .putLong("${key}_exp", expiryEpochMs)
            .apply()
    }

    fun getValidOAuthToken(email: String?): String? {
        if (email.isNullOrBlank()) return null
        val key = tokenKey(email)
        val expiry = prefs.getLong("${key}_exp", 0L)
        if (expiry in 1 until System.currentTimeMillis()) {
            return null
        }
        return decrypt(prefs.getString(key, null))
    }

    fun clearOAuthToken(email: String) {
        val key = tokenKey(email)
        prefs.edit()
            .remove(key)
            .remove("${key}_exp")
            .apply()
    }

    fun saveYouTubeApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_YOUTUBE_API).apply()
        } else {
            prefs.edit().putString(KEY_YOUTUBE_API, encrypt(trimmed)).apply()
        }
    }

    fun getYouTubeApiKey(): String {
        val stored = decrypt(prefs.getString(KEY_YOUTUBE_API, null))?.trim().orEmpty()
        if (stored.isNotEmpty()) return stored
        return BuildConfig.DEFAULT_YOUTUBE_API_KEY.trim()
    }

    fun saveGoogleWebClientId(clientId: String) {
        val trimmed = clientId.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_WEB_CLIENT_ID).apply()
        } else {
            prefs.edit().putString(KEY_WEB_CLIENT_ID, encrypt(trimmed)).apply()
        }
    }

    fun getGoogleWebClientId(): String {
        val stored = decrypt(prefs.getString(KEY_WEB_CLIENT_ID, null))?.trim().orEmpty()
        if (stored.isNotEmpty()) return stored
        return BuildConfig.DEFAULT_GOOGLE_WEB_CLIENT_ID.trim()
    }

    private fun tokenKey(email: String): String =
        "oauth_token_${email.trim().lowercase()}"

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "youtube_mobile_aes_gcm_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val PREFS_NAME = "secure_keystore_vault"
        private const val KEY_YOUTUBE_API = "enc_youtube_api_key"
        private const val KEY_WEB_CLIENT_ID = "enc_google_web_client_id"
    }
}

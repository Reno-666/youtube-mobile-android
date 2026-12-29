package com.youtubemobile.app.data.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.youtubemobile.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
 * Encrypts OAuth Access Tokens, Refresh Tokens, API Keys, and OAuth Client credentials.
 * Exposes [credentialsVersion] so UI screens automatically reload whenever credentials change.
 */
@Singleton
class KeystoreCryptoManager @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _credentialsVersion = MutableStateFlow(0)
    val credentialsVersion: StateFlow<Int> = _credentialsVersion.asStateFlow()

    private fun bumpVersion() {
        _credentialsVersion.update { it + 1 }
    }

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

    fun saveOAuthToken(
        email: String,
        accessToken: String,
        expiryEpochMs: Long,
        refreshToken: String? = null
    ) {
        val key = tokenKey(email)
        val editor = prefs.edit()
            .putString(key, encrypt(accessToken))
            .putLong("${key}_exp", expiryEpochMs)
        if (!refreshToken.isNullOrBlank()) {
            editor.putString("${key}_ref", encrypt(refreshToken))
        }
        editor.apply()
        bumpVersion()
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

    fun getOAuthRefreshToken(email: String?): String? {
        if (email.isNullOrBlank()) return null
        return decrypt(prefs.getString("${tokenKey(email)}_ref", null))
    }

    fun hasAnyStoredToken(email: String?): Boolean {
        if (email.isNullOrBlank()) return false
        return getValidOAuthToken(email) != null || getOAuthRefreshToken(email) != null
    }

    fun clearOAuthToken(email: String) {
        val key = tokenKey(email)
        prefs.edit()
            .remove(key)
            .remove("${key}_exp")
            .remove("${key}_ref")
            .apply()
        bumpVersion()
    }

    fun saveYouTubeApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_YOUTUBE_API).apply()
        } else {
            prefs.edit().putString(KEY_YOUTUBE_API, encrypt(trimmed)).apply()
        }
        bumpVersion()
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
        bumpVersion()
    }

    fun getGoogleWebClientId(): String {
        val stored = decrypt(prefs.getString(KEY_WEB_CLIENT_ID, null))?.trim().orEmpty()
        if (stored.isNotEmpty()) return stored
        return BuildConfig.DEFAULT_GOOGLE_WEB_CLIENT_ID.trim()
    }

    fun saveGoogleClientSecret(secret: String) {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(KEY_OAUTH_CLIENT_SECRET).apply()
        } else {
            prefs.edit().putString(KEY_OAUTH_CLIENT_SECRET, encrypt(trimmed)).apply()
        }
        bumpVersion()
    }

    fun getGoogleClientSecret(): String {
        return decrypt(prefs.getString(KEY_OAUTH_CLIENT_SECRET, null))?.trim().orEmpty()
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
        private const val KEY_OAUTH_CLIENT_SECRET = "enc_google_oauth_client_secret"
    }
}

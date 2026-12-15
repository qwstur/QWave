package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.UserSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts Yandex OAuth credentials using Android Keystore AES-256-GCM.
 * Never logs token values and stores only encrypted ciphertext in private preferences.
 */
class SecureTokenStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _session = MutableStateFlow(loadSession())
    val session: StateFlow<UserSession> = _session.asStateFlow()

    fun getYandexToken(): String? {
        val encrypted = prefs.getString(KEY_TOKEN_CIPHER, null) ?: return null
        val ivEncoded = prefs.getString(KEY_TOKEN_IV, null) ?: return null
        return runCatching {
            val cipherBytes = Base64.decode(encrypted, Base64.NO_WRAP)
            val iv = Base64.decode(ivEncoded, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrNull()
    }

    fun saveYandexSession(
        token: String,
        uid: String,
        displayName: String?,
        login: String?
    ) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encryptedBytes = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_TOKEN_CIPHER, Base64.encodeToString(encryptedBytes, Base64.NO_WRAP))
            .putString(KEY_TOKEN_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .putString(KEY_UID, uid)
            .putString(KEY_DISPLAY_NAME, displayName)
            .putString(KEY_LOGIN, login)
            .putBoolean(KEY_GUEST_MODE, false)
            .apply()

        _session.value = loadSession()
    }

    fun enterGuestMode() {
        prefs.edit()
            .putBoolean(KEY_GUEST_MODE, true)
            .apply()
        _session.value = loadSession()
    }

    fun signOutYandex(keepGuestMode: Boolean = true) {
        prefs.edit()
            .remove(KEY_TOKEN_CIPHER)
            .remove(KEY_TOKEN_IV)
            .remove(KEY_UID)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_LOGIN)
            .putBoolean(KEY_GUEST_MODE, keepGuestMode)
            .apply()
        _session.value = loadSession()
    }

    private fun loadSession(): UserSession {
        val hasToken = !prefs.getString(KEY_TOKEN_CIPHER, null).isNullOrBlank()
        val isGuest = prefs.getBoolean(KEY_GUEST_MODE, false)
        return UserSession(
            isYandexConnected = hasToken,
            isGuestMode = isGuest,
            yandexUid = prefs.getString(KEY_UID, null),
            displayName = prefs.getString(KEY_DISPLAY_NAME, null),
            login = prefs.getString(KEY_LOGIN, null)
        )
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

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

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "qwsturs_yandex_oauth_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "qwsturs_secure_auth"
        private const val KEY_TOKEN_CIPHER = "token_cipher"
        private const val KEY_TOKEN_IV = "token_iv"
        private const val KEY_UID = "yandex_uid"
        private const val KEY_DISPLAY_NAME = "yandex_display_name"
        private const val KEY_LOGIN = "yandex_login"
        private const val KEY_GUEST_MODE = "guest_mode"
    }
}

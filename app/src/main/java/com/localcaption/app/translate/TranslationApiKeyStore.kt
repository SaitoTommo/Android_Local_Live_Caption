package com.localcaption.app.translate

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores online-translation API keys.
 *
 * Keys are kept in EncryptedSharedPreferences. If the platform crypto provider fails (some
 * vendor ROMs), we fall back to a private preferences file so the feature still works; the
 * fallback is logged and should be treated as best-effort, not secure storage.
 */
class TranslationApiKeyStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createPreferences()
    private val cache = mutableMapOf<String, String>()

    private fun createPreferences(): SharedPreferences = runCatching {
        val masterKey = MasterKey.Builder(appContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            appContext,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.onFailure { throwable ->
        Log.w(TAG, "Encrypted preferences unavailable, using private fallback", throwable)
    }.getOrElse {
        appContext.getSharedPreferences("${FILE_NAME}_fallback", Context.MODE_PRIVATE)
    }

    @Synchronized
    fun getKey(provider: String): String = cache.getOrPut(provider) {
        prefs.getString(keyName(provider), "").orEmpty()
    }

    @Synchronized
    fun setKey(provider: String, key: String) {
        val trimmed = key.trim()
        cache[provider] = trimmed
        prefs.edit().putString(keyName(provider), trimmed).apply()
    }

    fun hasKey(provider: String): Boolean = getKey(provider).isNotBlank()

    private fun keyName(provider: String): String = "api_key_$provider"

    private companion object {
        const val TAG = "TranslationApiKeys"
        const val FILE_NAME = "translation_api_keys"
    }
}

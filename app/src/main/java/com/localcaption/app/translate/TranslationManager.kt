package com.localcaption.app.translate

import com.localcaption.app.R
import com.localcaption.app.localText

import android.content.Context
import android.util.LruCache
import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.data.prefs.SettingsRepository
import kotlinx.coroutines.flow.first

/**
 * Coordinates the three translation backends and a small in-memory translation cache.
 *
 * The cache is intentionally memory-only: history translations disappear when the process dies,
 * matching the current "no schema change" design.
 */
class TranslationManager(
    context: Context,
    private val settingsRepository: SettingsRepository,
) {

    val apiKeyStore = TranslationApiKeyStore(context)
    val mlKit = MlKitTranslationBackend(context)
    val liteRt = LiteRtTranslationBackend(context)
    val online = OnlineTranslationBackend(apiKeyStore)

    private val cache = LruCache<String, TranslationResult>(CACHE_ENTRIES)

    fun backend(id: TranslationBackendId): TranslationBackend = when (id) {
        TranslationBackendId.MLKIT -> mlKit
        TranslationBackendId.LITERT -> liteRt
        TranslationBackendId.ONLINE -> online
    }

    fun activeBackend(settings: AppSettings): TranslationBackend =
        backend(TranslationBackendId.fromKey(settings.translationBackend))

    fun targetLanguage(settings: AppSettings): TranslationLanguage =
        TranslationLanguage.fromCode(settings.translationTargetLanguage) ?: TranslationLanguage.CHINESE

    /**
     * Checks whether the selected backend can translate the configured direction.
     *
     * For ML Kit we use the configured source, or English as a sensible fallback before the first
     * caption arrives. Per-caption source mismatches surface as a translation error and a prompt to
     * download the missing pack.
     */
    suspend fun isReady(settings: AppSettings): Boolean {
        val backendId = TranslationBackendId.fromKey(settings.translationBackend)
        if (backendId == TranslationBackendId.ONLINE) {
            online.updateConfig(settings)
        }
        val target = targetLanguage(settings)
        val source = TranslationLanguage.fromCode(settings.translationSourceLanguage)
            ?: if (settings.translationBackend == AppSettings.TRANSLATION_BACKEND_MLKIT) {
                TranslationLanguage.ENGLISH
            } else {
                null
            }
        return activeBackend(settings).isReady(source, target)
    }

    suspend fun translate(
        text: String,
        settings: AppSettings,
        asrLanguageHint: String? = null,
    ): Result<TranslationResult> {
        if (text.isBlank()) {
            return Result.failure(IllegalArgumentException(localText(R.string.engine_empty_text)))
        }
        val backendId = TranslationBackendId.fromKey(settings.translationBackend)
        if (backendId == TranslationBackendId.ONLINE) {
            online.updateConfig(settings)
        }
        val target = targetLanguage(settings)
        val configuredSource = TranslationLanguage.fromCode(settings.translationSourceLanguage)
        val source = configuredSource
            ?: LanguageDetector.detect(text, asrLanguageHint ?: settings.language)

        val key = cacheKey(backendId, source, target, text)
        cache.get(key)?.let { return Result.success(it) }

        val backend = backend(backendId)
        val result = backend.translate(
            TranslationRequest(
                text = text,
                sourceLanguage = source,
                targetLanguage = target,
            ),
        )
        result.onSuccess { cache.put(key, it) }
        return result
    }

    suspend fun testOnline(target: TranslationLanguage): Result<TranslationResult> {
        val settings = settingsRepository.settings.first()
        online.updateConfig(settings)
        return online.translate(
            TranslationRequest(
                text = "Hello, this is a translation test.",
                sourceLanguage = TranslationLanguage.ENGLISH,
                targetLanguage = target,
            ),
        )
    }

    fun clearMemoryCache() {
        cache.evictAll()
    }

    fun releaseAll() {
        mlKit.release()
        liteRt.release()
        online.release()
        clearMemoryCache()
    }

    private fun cacheKey(
        backend: TranslationBackendId,
        source: TranslationLanguage,
        target: TranslationLanguage,
        text: String,
    ): String = "${backend.key}|${source.code}|${target.code}|$text"

    private companion object {
        const val CACHE_ENTRIES = 800
    }
}

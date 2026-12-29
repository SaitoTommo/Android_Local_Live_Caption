package com.localcaption.app.translate

import com.localcaption.app.R
import com.localcaption.app.localText

import android.content.Context
import android.util.Log
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.localcaption.app.data.model.TranslationLanguage
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * ML Kit on-device translation backend.
 *
 * Language packs are downloaded explicitly from the translation management screen; translating
 * never downloads a pack implicitly, so the realtime switch can be gated on real readiness.
 */
class MlKitTranslationBackend(
    context: Context,
) : TranslationBackend {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val translatorMutex = Mutex()
    private val translators = ConcurrentHashMap<String, Translator>()

    private val googlePlayAvailable: Boolean =
        GoogleApiAvailability.getInstance()
            .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS

    private val modelManager: RemoteModelManager? = if (googlePlayAvailable) {
        runCatching { RemoteModelManager.getInstance() }
            .onFailure { Log.w(TAG, "ML Kit model manager unavailable", it) }
            .getOrNull()
    } else {
        null
    }

    private val _status = MutableStateFlow<BackendStatus>(
        if (googlePlayAvailable) {
            BackendStatus.NotConfigured
        } else {
            BackendStatus.Unsupported(localText(R.string.engine_ml_kit_requires_google_play_services_on))
        },
    )
    override val status: StateFlow<BackendStatus> = _status.asStateFlow()

    private val _downloadedPacks = MutableStateFlow<Set<String>>(emptySet())
    val downloadedPacks: StateFlow<Set<String>> = _downloadedPacks.asStateFlow()

    private val _downloadingPacks = MutableStateFlow<Set<String>>(emptySet())
    val downloadingPacks: StateFlow<Set<String>> = _downloadingPacks.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        if (googlePlayAvailable) {
            scope.launch { refreshDownloaded() }
        }
    }

    override val id: TranslationBackendId = TranslationBackendId.MLKIT

    override suspend fun isReady(
        source: TranslationLanguage?,
        target: TranslationLanguage,
    ): Boolean {
        if (!googlePlayAvailable) return false
        val src = source ?: TranslationLanguage.ENGLISH
        if (src == target) return true
        val current = _downloadedPacks.value
        return src.mlKitCode() in current && target.mlKitCode() in current
    }

    override suspend fun translate(request: TranslationRequest): Result<TranslationResult> {
        if (!googlePlayAvailable) {
            return Result.failure(IllegalStateException(localText(R.string.engine_ml_kit_requires_google_play_services_on)))
        }
        val source = request.sourceLanguage ?: TranslationLanguage.ENGLISH
        val target = request.targetLanguage
        if (source == target) {
            return Result.success(
                TranslationResult(
                    text = request.text,
                    sourceLanguage = source,
                    targetLanguage = target,
                    backendId = id,
                ),
            )
        }

        val sourceCode = source.mlKitCode()
        val targetCode = target.mlKitCode()
        val packs = _downloadedPacks.value
        if (sourceCode !in packs || targetCode !in packs) {
            return Result.failure(
                IllegalStateException(
                    localText(R.string.engine_download_language_packs_for, source.displayName, target.displayName),
                ),
            )
        }

        return runCatching {
            val translator = translator(sourceCode, targetCode)
            val translated = translator.translate(request.text).awaitTask().trim()
            TranslationResult(
                text = translated,
                sourceLanguage = source,
                targetLanguage = target,
                backendId = id,
            )
        }.onFailure { throwable ->
            Log.w(TAG, "ML Kit translation failed", throwable)
        }
    }

    private suspend fun translator(sourceCode: String, targetCode: String): Translator {
        val key = "$sourceCode|$targetCode"
        translators[key]?.let { return it }
        return translatorMutex.withLock {
            translators[key] ?: Translation.getClient(
                TranslatorOptions.Builder()
                    .setSourceLanguage(sourceCode)
                    .setTargetLanguage(targetCode)
                    .build(),
            ).also { translators[key] = it }
        }
    }

    /** Re-reads the language packs installed on this device. */
    suspend fun refreshDownloaded() {
        val manager = modelManager ?: return
        runCatching {
            val models = manager
                .getDownloadedModels(TranslateRemoteModel::class.java)
                .awaitTask()
            _downloadedPacks.value = models.map { it.language }.toSet()
            _status.value = if (_downloadedPacks.value.isEmpty()) {
                BackendStatus.NotConfigured
            } else {
                BackendStatus.Ready
            }
            _error.value = null
        }.onFailure { throwable ->
            Log.w(TAG, "Unable to list ML Kit translation packs", throwable)
            _error.value = throwable.message ?: localText(R.string.engine_cannot_check_ml_kit_language_packs)
        }
    }

    suspend fun isPackDownloaded(language: TranslationLanguage): Boolean {
        val manager = modelManager ?: return false
        val code = language.mlKitCode()
        return runCatching {
            manager.isModelDownloaded(TranslateRemoteModel.Builder(code).build()).awaitTask()
        }.getOrDefault(code in _downloadedPacks.value)
    }

    /** Downloads one language pack. The pair UI calls this for both directions. */
    suspend fun downloadPack(language: TranslationLanguage): Result<Unit> {
        val manager = modelManager ?: return Result.failure(
            IllegalStateException(localText(R.string.engine_ml_kit_requires_google_play_services_on)),
        )
        val code = language.mlKitCode()
        if (TranslateLanguage.fromLanguageTag(code) == null) {
            return Result.failure(IllegalArgumentException(localText(R.string.engine_ml_kit_does_not_support, language.displayName)))
        }
        _downloadingPacks.update { it + code }
        _status.value = BackendStatus.Downloading(0f, localText(R.string.engine_downloading_pack, language.displayName))
        return runCatching {
            manager.download(
                TranslateRemoteModel.Builder(code).build(),
                DownloadConditions.Builder().build(),
            ).awaitTask()
            refreshDownloaded()
            _status.value = BackendStatus.Ready
        }.onFailure { throwable ->
            Log.w(TAG, "ML Kit pack download failed", throwable)
            _error.value = throwable.message ?: localText(R.string.engine_could_not_download_pack, language.displayName)
            _status.value = BackendStatus.Error(_error.value ?: localText(R.string.engine_download_failed))
        }.also {
            _downloadingPacks.update { packs -> packs - code }
        }
    }

    suspend fun deletePack(language: TranslationLanguage): Result<Unit> {
        val manager = modelManager ?: return Result.failure(
            IllegalStateException(localText(R.string.engine_ml_kit_requires_google_play_services_on)),
        )
        val code = language.mlKitCode()
        return runCatching {
            manager.deleteDownloadedModel(
                TranslateRemoteModel.Builder(code).build(),
            ).awaitTask()
            translators.keys
                .filter { key -> key.startsWith("$code|") || key.endsWith("|$code") }
                .forEach { key -> runCatching { translators.remove(key)?.close() } }
            refreshDownloaded()
        }.onFailure { throwable ->
            Log.w(TAG, "Unable to delete ML Kit pack", throwable)
            _error.value = throwable.message ?: localText(R.string.engine_could_not_remove_language_pack)
        }
    }

    override fun release() {
        translators.values.forEach { runCatching { it.close() } }
        translators.clear()
    }

    private fun TranslationLanguage.mlKitCode(): String = code

    private companion object {
        const val TAG = "MlKitTranslation"
    }
}

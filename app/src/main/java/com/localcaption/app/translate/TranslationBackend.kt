package com.localcaption.app.translate

import com.localcaption.app.R
import com.localcaption.app.localText

import com.localcaption.app.data.model.TranslationLanguage
import kotlinx.coroutines.flow.StateFlow

/** Selectable translation engine. */
enum class TranslationBackendId(
    val key: String,
    private val labelRes: Int,
    val isOnline: Boolean,
) {
    MLKIT("mlkit", R.string.backend_mlkit, false),
    LITERT("litert", R.string.engine_local_llm, false),
    ONLINE("online", R.string.engine_online_api, true),
    ;

    val label: String get() = localText(labelRes)

    companion object {
        fun fromKey(key: String?): TranslationBackendId =
            entries.firstOrNull { it.key == key } ?: MLKIT
    }
}

/** Observable state of one backend (model/pack/config readiness). */
sealed interface BackendStatus {
    data object NotConfigured : BackendStatus
    data class Downloading(val progress: Float, val text: String) : BackendStatus
    data class Loading(val text: String) : BackendStatus
    data object Ready : BackendStatus
    data class Error(val message: String) : BackendStatus
    data class Unsupported(val message: String) : BackendStatus
}

data class TranslationRequest(
    val text: String,
    val sourceLanguage: TranslationLanguage?,
    val targetLanguage: TranslationLanguage,
)

data class TranslationResult(
    val text: String,
    val sourceLanguage: TranslationLanguage,
    val targetLanguage: TranslationLanguage,
    val backendId: TranslationBackendId,
)

/**
 * A pluggable translation engine.
 *
 * Implementations must be safe to call from a single background coordinator; heavy resources
 * (LiteRT engine, ML Kit translator) are created lazily and released through [release].
 */
interface TranslationBackend {
    val id: TranslationBackendId
    val status: StateFlow<BackendStatus>

    /** `true` when the engine can translate the given direction right now. */
    suspend fun isReady(
        source: TranslationLanguage?,
        target: TranslationLanguage,
    ): Boolean

    suspend fun translate(request: TranslationRequest): Result<TranslationResult>

    /** Releases native/model resources. The backend can be used again afterwards. */
    fun release()
}

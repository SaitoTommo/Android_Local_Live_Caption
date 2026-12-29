package com.localcaption.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.localcaption.app.data.model.AsrModelType
import com.localcaption.app.data.model.AudioSourceType
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

private val Context.appSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "app_settings",
)

/**
 * Reads and writes [AppSettings] from a Preferences DataStore.
 */
class SettingsRepository(context: Context) {

    private val dataStore: DataStore<Preferences> =
        context.applicationContext.appSettingsDataStore

    val settings: Flow<AppSettings> = dataStore.data
        .catch { throwable ->
            if (throwable is IOException) {
                emit(emptyPreferences())
            } else {
                throw throwable
            }
        }
        .map { preferences -> preferences.toSettings() }

    // Keep tab switches from rebuilding the screen with defaults before DataStore
    // emits. Workers still read settings.first() for the persisted session snapshot.
    val uiSettings = settings.stateIn(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        SharingStarted.Eagerly,
        AppSettings.DEFAULTS,
    )

    /** Applies every field of [settings] in a single transaction. */
    suspend fun update(settings: AppSettings) {
        val sanitized = settings.sanitized()
        dataStore.edit { preferences ->
            preferences[Keys.AUDIO_SOURCE] = sanitized.audioSource.name
            preferences[Keys.ASR_MODEL] = sanitized.asrModel.name
            preferences[Keys.LANGUAGE] = sanitized.language.ifBlank { AppSettings.LANGUAGE_AUTO }
            preferences[Keys.SHOW_TIMESTAMPS] = sanitized.showTimestamps
            preferences[Keys.FONT_SIZE_SP] = sanitized.fontSizeSp
            preferences[Keys.NUM_THREADS] = sanitized.numThreads
            preferences[Keys.EXECUTION_PROVIDER] = sanitized.executionProvider
            preferences[Keys.ENABLE_DIARIZATION] = sanitized.enableDiarization
            preferences[Keys.DIARIZATION_THRESHOLD] = sanitized.diarizationThreshold
            preferences[Keys.VAD_THRESHOLD] = sanitized.vadThreshold
            preferences[Keys.VAD_SILENCE_MS] = sanitized.vadSilenceMs
            preferences[Keys.PRE_ROLL_SILENCE_RATIO] = sanitized.preRollSilenceRatio
            preferences[Keys.MAX_SEGMENT_DURATION_MS] = sanitized.maxSegmentDurationMs
            preferences[Keys.SEMANTIC_ENDPOINT_ENABLED] = sanitized.semanticEndpointEnabled
            preferences[Keys.CANDIDATE_MS] = sanitized.endpointTiming.candidateMs
            preferences[Keys.TIMEOUT_MS] = sanitized.endpointTiming.timeoutMs
            preferences[Keys.MAX_CUE_MS] = sanitized.endpointTiming.maxCueMs
            preferences[Keys.SMART_TURN_NNAPI_ENABLED] = sanitized.smartTurnNnapiEnabled
            preferences[Keys.OVERLAY_BG_ALPHA] = sanitized.overlayBgAlpha
            preferences[Keys.OVERLAY_MAX_LINES] = sanitized.overlayMaxLines
            preferences[Keys.EXPORT_INCLUDE_SPEAKER] = sanitized.exportIncludeSpeaker
            preferences[Keys.EXPORT_INCLUDE_TIMESTAMPS] = sanitized.exportIncludeTimestamps
            preferences[Keys.TRANSLATION_ENABLED] = sanitized.translationEnabled
            preferences[Keys.TRANSLATION_BACKEND] = sanitized.translationBackend
            preferences[Keys.TRANSLATION_TARGET_LANGUAGE] = sanitized.translationTargetLanguage
            preferences[Keys.TRANSLATION_SOURCE_LANGUAGE] = sanitized.translationSourceLanguage
            preferences[Keys.ONLINE_PROVIDER] = sanitized.onlineProvider
            preferences[Keys.ONLINE_BASE_URL] = sanitized.onlineBaseUrl
            preferences[Keys.ONLINE_MODEL] = sanitized.onlineModel
        }
    }

    suspend fun updateAudioSource(audioSource: AudioSourceType) {
        dataStore.edit { it[Keys.AUDIO_SOURCE] = audioSource.name }
    }

    suspend fun updateAsrModel(asrModel: AsrModelType) {
        dataStore.edit { it[Keys.ASR_MODEL] = asrModel.name }
    }

    suspend fun updateLanguage(language: String) {
        dataStore.edit {
            it[Keys.LANGUAGE] = language.ifBlank { AppSettings.LANGUAGE_AUTO }
        }
    }

    suspend fun updateShowTimestamps(showTimestamps: Boolean) {
        dataStore.edit { it[Keys.SHOW_TIMESTAMPS] = showTimestamps }
    }

    suspend fun updateFontSizeSp(fontSizeSp: Float) {
        dataStore.edit { it[Keys.FONT_SIZE_SP] = fontSizeSp.coerceIn(10f, 96f) }
    }

    suspend fun updateNumThreads(numThreads: Int) {
        dataStore.edit {
            it[Keys.NUM_THREADS] = numThreads.coerceIn(
                AppSettings.MIN_NUM_THREADS,
                AppSettings.MAX_NUM_THREADS,
            )
        }
    }

    suspend fun updateEnableDiarization(enableDiarization: Boolean) {
        dataStore.edit { it[Keys.ENABLE_DIARIZATION] = enableDiarization }
    }

    suspend fun updateDiarizationThreshold(diarizationThreshold: Float) {
        dataStore.edit { it[Keys.DIARIZATION_THRESHOLD] = diarizationThreshold.coerceIn(0f, 1f) }
    }

    suspend fun updateVadSilenceMs(vadSilenceMs: Int) {
        dataStore.edit {
            it[Keys.VAD_SILENCE_MS] = vadSilenceMs.coerceIn(
                AppSettings.MIN_VAD_SILENCE_MS,
                AppSettings.MAX_VAD_SILENCE_MS,
            )
        }
    }

    suspend fun updateMaxSegmentDurationMs(maxSegmentDurationMs: Int) {
        dataStore.edit {
            it[Keys.MAX_SEGMENT_DURATION_MS] = maxSegmentDurationMs.coerceIn(
                AppSettings.MIN_SEGMENT_DURATION_MS,
                AppSettings.MAX_SEGMENT_DURATION_MS,
            )
        }
    }

    suspend fun updateSemanticEndpointEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SEMANTIC_ENDPOINT_ENABLED] = enabled }
    }

    suspend fun updateSmartTurnNnapiEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SMART_TURN_NNAPI_ENABLED] = enabled }
    }

    suspend fun updateOverlayBgAlpha(overlayBgAlpha: Float) {
        dataStore.edit {
            it[Keys.OVERLAY_BG_ALPHA] = overlayBgAlpha.coerceIn(
                AppSettings.MIN_OVERLAY_ALPHA,
                AppSettings.MAX_OVERLAY_ALPHA,
            )
        }
    }

    suspend fun updateOverlayMaxLines(overlayMaxLines: Int) {
        dataStore.edit {
            it[Keys.OVERLAY_MAX_LINES] = overlayMaxLines.coerceIn(
                AppSettings.MIN_OVERLAY_LINES,
                AppSettings.MAX_OVERLAY_LINES,
            )
        }
    }

    suspend fun updateExportIncludeSpeaker(exportIncludeSpeaker: Boolean) {
        dataStore.edit { it[Keys.EXPORT_INCLUDE_SPEAKER] = exportIncludeSpeaker }
    }

    suspend fun updateExportIncludeTimestamps(exportIncludeTimestamps: Boolean) {
        dataStore.edit { it[Keys.EXPORT_INCLUDE_TIMESTAMPS] = exportIncludeTimestamps }
    }

    suspend fun updateTranslationEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.TRANSLATION_ENABLED] = enabled }
    }

    suspend fun updateTranslationBackend(backend: String) {
        dataStore.edit { it[Keys.TRANSLATION_BACKEND] = backend }
    }

    suspend fun updateTranslationTargetLanguage(language: String) {
        dataStore.edit { it[Keys.TRANSLATION_TARGET_LANGUAGE] = language }
    }

    suspend fun updateTranslationSourceLanguage(language: String) {
        dataStore.edit { it[Keys.TRANSLATION_SOURCE_LANGUAGE] = language }
    }

    suspend fun updateOnlineProvider(provider: String) {
        dataStore.edit { it[Keys.ONLINE_PROVIDER] = provider }
    }

    suspend fun updateOnlineBaseUrl(baseUrl: String) {
        dataStore.edit { it[Keys.ONLINE_BASE_URL] = baseUrl.ifBlank { "https://api.openai.com/v1" } }
    }

    suspend fun updateOnlineModel(model: String) {
        dataStore.edit { it[Keys.ONLINE_MODEL] = model.ifBlank { "gpt-4o-mini" } }
    }

    private fun Preferences.toSettings(): AppSettings {
        val defaults = AppSettings.DEFAULTS
        return AppSettings(
            audioSource = this[Keys.AUDIO_SOURCE]
                ?.let { name -> runCatching { AudioSourceType.valueOf(name) }.getOrNull() }
                ?: defaults.audioSource,
            asrModel = this[Keys.ASR_MODEL]
                ?.let { name -> runCatching { AsrModelType.valueOf(name) }.getOrNull() }
                ?: defaults.asrModel,
            language = this[Keys.LANGUAGE] ?: defaults.language,
            showTimestamps = this[Keys.SHOW_TIMESTAMPS] ?: defaults.showTimestamps,
            fontSizeSp = this[Keys.FONT_SIZE_SP] ?: defaults.fontSizeSp,
            numThreads = this[Keys.NUM_THREADS] ?: defaults.numThreads,
            executionProvider = this[Keys.EXECUTION_PROVIDER] ?: defaults.executionProvider,
            enableDiarization = this[Keys.ENABLE_DIARIZATION] ?: defaults.enableDiarization,
            diarizationThreshold = this[Keys.DIARIZATION_THRESHOLD]
                ?: defaults.diarizationThreshold,
            vadThreshold = this[Keys.VAD_THRESHOLD] ?: defaults.vadThreshold,
            vadSilenceMs = this[Keys.VAD_SILENCE_MS] ?: defaults.vadSilenceMs,
            preRollSilenceRatio = this[Keys.PRE_ROLL_SILENCE_RATIO] ?: defaults.preRollSilenceRatio,
            maxSegmentDurationMs = this[Keys.MAX_SEGMENT_DURATION_MS]
                ?: defaults.maxSegmentDurationMs,
            semanticEndpointEnabled = this[Keys.SEMANTIC_ENDPOINT_ENABLED]
                ?: defaults.semanticEndpointEnabled,
            endpointTiming = EndpointTiming(
                candidateMs = this[Keys.CANDIDATE_MS] ?: defaults.endpointTiming.candidateMs,
                timeoutMs = this[Keys.TIMEOUT_MS] ?: defaults.endpointTiming.timeoutMs,
                maxCueMs = this[Keys.MAX_CUE_MS] ?: defaults.endpointTiming.maxCueMs,
            ),
            smartTurnNnapiEnabled = this[Keys.SMART_TURN_NNAPI_ENABLED]
                ?: defaults.smartTurnNnapiEnabled,
            overlayBgAlpha = this[Keys.OVERLAY_BG_ALPHA] ?: defaults.overlayBgAlpha,
            overlayMaxLines = this[Keys.OVERLAY_MAX_LINES] ?: defaults.overlayMaxLines,
            exportIncludeSpeaker = this[Keys.EXPORT_INCLUDE_SPEAKER]
                ?: defaults.exportIncludeSpeaker,
            exportIncludeTimestamps = this[Keys.EXPORT_INCLUDE_TIMESTAMPS]
                ?: defaults.exportIncludeTimestamps,
            translationEnabled = this[Keys.TRANSLATION_ENABLED] ?: defaults.translationEnabled,
            translationBackend = this[Keys.TRANSLATION_BACKEND] ?: defaults.translationBackend,
            translationTargetLanguage = this[Keys.TRANSLATION_TARGET_LANGUAGE]
                ?: defaults.translationTargetLanguage,
            translationSourceLanguage = this[Keys.TRANSLATION_SOURCE_LANGUAGE]
                ?: defaults.translationSourceLanguage,
            onlineProvider = this[Keys.ONLINE_PROVIDER] ?: defaults.onlineProvider,
            onlineBaseUrl = this[Keys.ONLINE_BASE_URL] ?: defaults.onlineBaseUrl,
            onlineModel = this[Keys.ONLINE_MODEL] ?: defaults.onlineModel,
        ).sanitized()
    }

    private object Keys {
        val AUDIO_SOURCE = stringPreferencesKey("audio_source")
        val ASR_MODEL = stringPreferencesKey("asr_model")
        val LANGUAGE = stringPreferencesKey("language")
        val SHOW_TIMESTAMPS = booleanPreferencesKey("show_timestamps")
        val FONT_SIZE_SP = floatPreferencesKey("font_size_sp")
        val NUM_THREADS = intPreferencesKey("num_threads")
        val EXECUTION_PROVIDER = stringPreferencesKey("execution_provider")
        val ENABLE_DIARIZATION = booleanPreferencesKey("enable_diarization")
        val DIARIZATION_THRESHOLD = floatPreferencesKey("diarization_threshold")
        val VAD_THRESHOLD = floatPreferencesKey("vad_threshold")
        val VAD_SILENCE_MS = intPreferencesKey("vad_silence_ms")
        val PRE_ROLL_SILENCE_RATIO = floatPreferencesKey("pre_roll_silence_ratio")
        val MAX_SEGMENT_DURATION_MS = intPreferencesKey("max_segment_duration_ms")
        val SEMANTIC_ENDPOINT_ENABLED = booleanPreferencesKey("semantic_endpoint_enabled")
        val CANDIDATE_MS = intPreferencesKey("endpoint_candidate_ms")
        val TIMEOUT_MS = intPreferencesKey("endpoint_timeout_ms")
        val MAX_CUE_MS = intPreferencesKey("endpoint_max_cue_ms")
        val SMART_TURN_NNAPI_ENABLED = booleanPreferencesKey("smart_turn_nnapi_enabled")
        val OVERLAY_BG_ALPHA = floatPreferencesKey("overlay_bg_alpha")
        val OVERLAY_MAX_LINES = intPreferencesKey("overlay_max_lines")
        val EXPORT_INCLUDE_SPEAKER = booleanPreferencesKey("export_include_speaker")
        val EXPORT_INCLUDE_TIMESTAMPS = booleanPreferencesKey("export_include_timestamps")
        val TRANSLATION_ENABLED = booleanPreferencesKey("translation_enabled")
        val TRANSLATION_BACKEND = stringPreferencesKey("translation_backend")
        val TRANSLATION_TARGET_LANGUAGE = stringPreferencesKey("translation_target_language")
        val TRANSLATION_SOURCE_LANGUAGE = stringPreferencesKey("translation_source_language")
        val ONLINE_PROVIDER = stringPreferencesKey("online_provider")
        val ONLINE_BASE_URL = stringPreferencesKey("online_base_url")
        val ONLINE_MODEL = stringPreferencesKey("online_model")
    }
}

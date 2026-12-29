package com.localcaption.app.translate

import com.localcaption.app.R
import com.localcaption.app.localText

import android.text.Html
import android.util.Log
import com.localcaption.app.data.model.TranslationLanguage
import com.localcaption.app.data.prefs.AppSettings
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** Supported online translation providers. */
enum class OnlineProvider(
    val key: String,
    private val displayNameRes: Int,
    val defaultBaseUrl: String,
    val defaultModel: String,
) {
    OPENAI(
        "openai",
        R.string.engine_openai_compatible,
        "https://api.openai.com/v1",
        "gpt-4o-mini",
    ),
    DEEPL(
        "deepl",
        R.string.provider_deepl,
        "https://api-free.deepl.com/v2/translate",
        "",
    ),
    GOOGLE(
        "google",
        R.string.provider_google,
        "https://translation.googleapis.com/language/translate/v2",
        "",
    ),
    ;

    val displayName: String get() = localText(displayNameRes)

    companion object {
        fun fromKey(key: String?): OnlineProvider =
            entries.firstOrNull { it.key == key } ?: OPENAI
    }
}

data class OnlineTranslateConfig(
    val provider: OnlineProvider,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && baseUrl.isNotBlank() &&
            (provider != OnlineProvider.OPENAI || model.isNotBlank())
}

/**
 * User-provided online translation backend.
 *
 * Supports an OpenAI-compatible chat-completions endpoint (OpenAI, DeepSeek, Ollama, LM Studio,
 * vLLM, ...), DeepL, and Google Cloud Translation v2. Text leaves the device only when this
 * backend is explicitly selected and configured.
 */
class OnlineTranslationBackend(
    private val keyStore: TranslationApiKeyStore,
) : TranslationBackend {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _status = MutableStateFlow<BackendStatus>(BackendStatus.NotConfigured)
    override val status: StateFlow<BackendStatus> = _status.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    @Volatile
    private var config: OnlineTranslateConfig = OnlineTranslateConfig(
        OnlineProvider.OPENAI,
        OnlineProvider.OPENAI.defaultBaseUrl,
        OnlineProvider.OPENAI.defaultModel,
        "",
    )

    override val id: TranslationBackendId = TranslationBackendId.ONLINE

    fun currentConfig(): OnlineTranslateConfig = config

    /** Refreshes the provider/key/base URL from the current settings snapshot. */
    fun updateConfig(settings: AppSettings) {
        val provider = OnlineProvider.fromKey(settings.onlineProvider)
        val key = keyStore.getKey(provider.key)
        val baseUrl = effectiveBaseUrl(provider, settings.onlineBaseUrl)
        val model = settings.onlineModel.ifBlank { provider.defaultModel }
        config = OnlineTranslateConfig(provider, baseUrl, model, key)
        _status.value = if (config.isConfigured) {
            BackendStatus.Ready
        } else {
            BackendStatus.NotConfigured
        }
    }

    fun saveApiKey(provider: OnlineProvider, key: String) {
        keyStore.setKey(provider.key, key)
    }

    fun apiKey(provider: OnlineProvider): String = keyStore.getKey(provider.key)

    override suspend fun isReady(
        source: TranslationLanguage?,
        target: TranslationLanguage,
    ): Boolean = config.isConfigured

    override suspend fun translate(request: TranslationRequest): Result<TranslationResult> {
        val snapshot = config
        if (!snapshot.isConfigured) {
            return Result.failure(IllegalStateException(localText(R.string.engine_enter_an_api_key_in_translation_first)))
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
        return runCatching {
            withContext(Dispatchers.IO) {
                when (snapshot.provider) {
                    OnlineProvider.OPENAI -> translateOpenAi(snapshot, request, source, target)
                    OnlineProvider.DEEPL -> translateDeepL(snapshot, request, source, target)
                    OnlineProvider.GOOGLE -> translateGoogle(snapshot, request, source, target)
                }
            }
        }.onFailure { throwable ->
            Log.w(TAG, "Online translation failed", throwable)
            _error.value = throwable.message ?: localText(R.string.engine_online_translation_failed)
        }
    }

    override fun release() = Unit

    private fun translateOpenAi(
        config: OnlineTranslateConfig,
        request: TranslationRequest,
        source: TranslationLanguage,
        target: TranslationLanguage,
    ): TranslationResult {
        val url = if (config.baseUrl.endsWith("/chat/completions")) {
            config.baseUrl
        } else {
            "${config.baseUrl.trimEnd('/')}/chat/completions"
        }
        val prompt = buildString {
            append("You are a professional translation engine. ")
            append("Translate from ${source.englishName} to ${target.englishName}. ")
            append("Output only the translation, without explanations, quotes, or notes. ")
            append("Preserve names, numbers, and punctuation.")
        }
        val body = JSONObject().apply {
            put("model", config.model)
            put("temperature", 0)
            put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", prompt))
                    put(JSONObject().put("role", "user").put("content", request.text))
                },
            )
        }
        val httpRequest = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val json = executeJson(httpRequest)
        val content = json.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()
            .trim()
        if (content.isBlank()) error(localText(R.string.engine_the_openai_compatible_api_returned_no_translation))
        return TranslationResult(cleanOutput(content), source, target, id)
    }

    private fun translateDeepL(
        config: OnlineTranslateConfig,
        request: TranslationRequest,
        source: TranslationLanguage,
        target: TranslationLanguage,
    ): TranslationResult {
        val form = FormBody.Builder()
            .add("auth_key", config.apiKey)
            .add("text", request.text)
            .add("target_lang", deeplCode(target))
            .apply {
                if (source != target) add("source_lang", deeplCode(source))
            }
            .build()
        val httpRequest = Request.Builder()
            .url(config.baseUrl)
            .post(form)
            .build()
        val json = executeJson(httpRequest)
        val text = json.optJSONArray("translations")
            ?.optJSONObject(0)
            ?.optString("text")
            .orEmpty()
            .trim()
        if (text.isBlank()) error(localText(R.string.engine_deepl_returned_no_translation))
        return TranslationResult(text, source, target, id)
    }

    private fun translateGoogle(
        config: OnlineTranslateConfig,
        request: TranslationRequest,
        source: TranslationLanguage,
        target: TranslationLanguage,
    ): TranslationResult {
        val separator = if (config.baseUrl.contains('?')) '&' else '?'
        val url = "${config.baseUrl}${separator}key=${URLEncoder.encode(config.apiKey, "UTF-8")}"
        val body = JSONObject().apply {
            put("q", request.text)
            put("target", googleCode(target))
            put("format", "text")
            if (source != target) put("source", googleCode(source))
        }
        val httpRequest = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val json = executeJson(httpRequest)
        val raw = json.optJSONObject("data")
            ?.optJSONArray("translations")
            ?.optJSONObject(0)
            ?.optString("translatedText")
            .orEmpty()
        val text = Html.fromHtml(raw, Html.FROM_HTML_MODE_LEGACY).toString().trim()
        if (text.isBlank()) error(localText(R.string.engine_google_translate_returned_no_translation))
        return TranslationResult(text, source, target, id)
    }

    private fun executeJson(request: Request): JSONObject {
        httpClient.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("HTTP ${response.code}：${text.take(240)}")
            }
            return JSONObject(text)
        }
    }

    private fun cleanOutput(raw: String): String {
        var text = raw.trim()
        val thinkEnd = text.lastIndexOf("</think>")
        if (thinkEnd >= 0) {
            text = text.substring(thinkEnd + "</think>".length).trim()
        }
        return text
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .removeSurrounding("\"")
            .trim()
            .removePrefix("译文：")
            .removePrefix("Translation:")
            .trim()
    }

    private fun effectiveBaseUrl(
        provider: OnlineProvider,
        configured: String,
    ): String {
        val trimmed = configured.trim()
        if (trimmed.isBlank()) return provider.defaultBaseUrl
        if (provider != OnlineProvider.OPENAI && trimmed.contains("api.openai.com")) {
            return provider.defaultBaseUrl
        }
        return trimmed
    }

    private fun deeplCode(language: TranslationLanguage): String = when (language) {
        TranslationLanguage.CHINESE -> "ZH"
        TranslationLanguage.ENGLISH -> "EN"
        TranslationLanguage.JAPANESE -> "JA"
        TranslationLanguage.KOREAN -> "KO"
        TranslationLanguage.SPANISH -> "ES"
        TranslationLanguage.FRENCH -> "FR"
        TranslationLanguage.GERMAN -> "DE"
        TranslationLanguage.RUSSIAN -> "RU"
        TranslationLanguage.PORTUGUESE -> "PT-PT"
        TranslationLanguage.ITALIAN -> "IT"
        TranslationLanguage.ARABIC -> "AR"
        TranslationLanguage.THAI -> "TH"
        TranslationLanguage.VIETNAMESE -> "VI"
        TranslationLanguage.INDONESIAN -> "ID"
        TranslationLanguage.HINDI -> "HI"
        TranslationLanguage.TURKISH -> "TR"
        TranslationLanguage.DUTCH -> "NL"
        TranslationLanguage.POLISH -> "PL"
        TranslationLanguage.UKRAINIAN -> "UK"
    }

    private fun googleCode(language: TranslationLanguage): String = when (language) {
        TranslationLanguage.CHINESE -> "zh-CN"
        TranslationLanguage.ENGLISH -> "en"
        TranslationLanguage.JAPANESE -> "ja"
        TranslationLanguage.KOREAN -> "ko"
        TranslationLanguage.SPANISH -> "es"
        TranslationLanguage.FRENCH -> "fr"
        TranslationLanguage.GERMAN -> "de"
        TranslationLanguage.RUSSIAN -> "ru"
        TranslationLanguage.PORTUGUESE -> "pt"
        TranslationLanguage.ITALIAN -> "it"
        TranslationLanguage.ARABIC -> "ar"
        TranslationLanguage.THAI -> "th"
        TranslationLanguage.VIETNAMESE -> "vi"
        TranslationLanguage.INDONESIAN -> "id"
        TranslationLanguage.HINDI -> "hi"
        TranslationLanguage.TURKISH -> "tr"
        TranslationLanguage.DUTCH -> "nl"
        TranslationLanguage.POLISH -> "pl"
        TranslationLanguage.UKRAINIAN -> "uk"
    }

    private companion object {
        const val TAG = "OnlineTranslation"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

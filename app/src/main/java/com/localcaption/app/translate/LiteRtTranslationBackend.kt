package com.localcaption.app.translate

import com.localcaption.app.R
import com.localcaption.app.localText

import android.content.Context
import android.net.Uri
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.Role
import com.google.ai.edge.litertlm.ThinkingConfig
import com.localcaption.app.data.model.TranslationLanguage
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** One downloadable LiteRT-LM model. */
data class LiteRtModelSpec(
    val id: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    private val descriptionRes: Int,
) {
    val description: String get() = localText(descriptionRes)
}

/**
 * Local LLM translation backend built on Google's LiteRT-LM runtime.
 *
 * The runtime AAR is bundled; only the `.litertlm` model is downloaded/imported. Qwen3.5-0.8B
 * int8 is the default model. Inference runs fully on-device.
 */
class LiteRtTranslationBackend(
    context: Context,
) : TranslationBackend {

    private val appContext = context.applicationContext
    private val modelDir = File(appContext.filesDir, "translation/litert").apply { mkdirs() }
    private val cacheDir = File(appContext.cacheDir, "litertlm").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inferenceMutex = Mutex()
    private val engineMutex = Mutex()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var downloadJob: Job? = null

    private val preferences =
        appContext.getSharedPreferences("translation_litert", Context.MODE_PRIVATE)

    @Volatile
    private var selectedSpec: LiteRtModelSpec =
        CATALOG.firstOrNull { it.id == preferences.getString(SELECTED_MODEL_KEY, null) }
            ?: DEFAULT_SPEC

    private val _status = MutableStateFlow<BackendStatus>(BackendStatus.NotConfigured)
    override val status: StateFlow<BackendStatus> = _status.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    override val id: TranslationBackendId = TranslationBackendId.LITERT

    val spec: LiteRtModelSpec
        get() = selectedSpec

    val catalog: List<LiteRtModelSpec>
        get() = CATALOG

    val modelFile: File
        get() = File(modelDir, selectedSpec.fileName)

    val isModelInstalled: Boolean
        get() = isInstalled(selectedSpec)

    fun isInstalled(model: LiteRtModelSpec): Boolean {
        val file = File(modelDir, model.fileName)
        return file.isFile && file.length() > MIN_MODEL_BYTES
    }

    fun installedSpecs(): List<LiteRtModelSpec> = CATALOG.filter { isInstalled(it) }

    /** Selects the model used for translation. Releases the old engine if the model changes. */
    fun selectModel(model: LiteRtModelSpec) {
        if (selectedSpec.id == model.id) return
        if (downloadJob?.isActive == true) {
            cancelDownload()
        }
        release()
        selectedSpec = model
        preferences.edit().putString(SELECTED_MODEL_KEY, model.id).apply()
        _error.value = null
        refreshStatus()
    }

    init {
        refreshStatus()
    }

    fun refreshStatus() {
        if (downloadJob?.isActive == true) return
        _status.value = when {
            isModelInstalled -> BackendStatus.Ready
            else -> BackendStatus.NotConfigured
        }
    }

    override suspend fun isReady(
        source: TranslationLanguage?,
        target: TranslationLanguage,
    ): Boolean = isModelInstalled

    override suspend fun translate(request: TranslationRequest): Result<TranslationResult> {
        if (!isModelInstalled) {
            return Result.failure(IllegalStateException(localText(R.string.engine_local_translation_model_not_installed_about_920)))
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
            withContext(Dispatchers.Default) {
                inferenceMutex.withLock {
                    val loaded = ensureEngine()
                    val systemPrompt = buildSystemPrompt(source, target)
                    val maxTokens = (request.text.length * 2).coerceIn(96, 512)
                    val conversationConfig = ConversationConfig(
                        systemInstruction = Contents.of(systemPrompt),
                        maxOutputToken = maxTokens,
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                    )
                    val raw = loaded.createConversation(conversationConfig).use { conversation ->
                        conversation.sendMessage(
                            Message.user(request.text.take(MAX_INPUT_CHARS)),
                        ).toString()
                    }
                    val cleaned = cleanOutput(raw)
                    if (cleaned.isBlank()) {
                        error(localText(R.string.engine_local_model_returned_no_translation))
                    }
                    TranslationResult(
                        text = cleaned,
                        sourceLanguage = source,
                        targetLanguage = target,
                        backendId = id,
                    )
                }
            }
        }.onFailure { throwable ->
            Log.w(TAG, "LiteRT translation failed", throwable)
            _error.value = throwable.message ?: localText(R.string.engine_local_translation_failed)
            if (throwable is OutOfMemoryError) {
                release()
                _status.value = BackendStatus.Error(localText(R.string.engine_low_memory_local_model_unloaded))
            }
        }
    }

    private suspend fun ensureEngine(): Engine = engineMutex.withLock {
        engine?.takeIf { it.isInitialized() }?.let { return@withLock it }
        _status.value = BackendStatus.Loading(localText(R.string.engine_loading_local_translation_model))
        _error.value = null
        val created = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(threadCount = DEFAULT_THREADS),
                maxNumTokens = CONTEXT_TOKENS,
                cacheDir = cacheDir.absolutePath,
            ),
        )
        try {
            created.initialize()
            engine = created
            _status.value = BackendStatus.Ready
            created
        } catch (throwable: Throwable) {
            runCatching { created.close() }
            _status.value = BackendStatus.Error(
                throwable.message ?: localText(R.string.engine_could_not_load_local_translation_model),
            )
            throw throwable
        }
    }

    private fun buildSystemPrompt(
        source: TranslationLanguage,
        target: TranslationLanguage,
    ): String = buildString {
        append("You are a professional translation engine. ")
        append("Translate the user's text from ${source.englishName} to ${target.englishName}. ")
        append("Output only the translation. ")
        append("Do not explain, do not add quotes, do not repeat the source text, ")
        append("and do not add notes. Preserve names, numbers, and punctuation.")
    }

    private fun cleanOutput(raw: String): String {
        var text = raw.trim()
        val thinkEnd = text.lastIndexOf("</think>")
        if (thinkEnd >= 0) {
            text = text.substring(thinkEnd + "</think>".length).trim()
        }
        text = text
            .replace("<|im_end|>", "")
            .replace("<|endoftext|>", "")
            .replace("<|im_start|>", "")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
            .removeSurrounding("\"")
            .trim()
        val prefixes = listOf("译文：", "翻译：", "Translation:", "Translated text:")
        for (prefix in prefixes) {
            if (text.startsWith(prefix, ignoreCase = true)) {
                text = text.substring(prefix.length).trim()
            }
        }
        return text.trim()
    }

    /** Starts downloading the default model. Progress is exposed through [status]. */
    fun startDownload() {
        if (downloadJob?.isActive == true) return
        if (isModelInstalled) {
            _status.value = BackendStatus.Ready
            return
        }
        downloadJob = scope.launch {
            val temp = File(modelDir, "${spec.fileName}.part")
            try {
                modelDir.mkdirs()
                temp.delete()
                _status.value = BackendStatus.Downloading(0f, localText(R.string.engine_downloading, spec.displayName))
                val request = Request.Builder()
                    .url(spec.downloadUrl)
                    .header("User-Agent", USER_AGENT)
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error(localText(R.string.engine_model_download_failed_http, response.code))
                    }
                    val body = response.body ?: error(localText(R.string.engine_empty_download_response))
                    val total = if (body.contentLength() > 0L) {
                        body.contentLength()
                    } else {
                        spec.sizeBytes
                    }
                    var readTotal = 0L
                    var lastReported = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(temp).use { output ->
                            val buffer = ByteArray(DOWNLOAD_BUFFER_BYTES)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                readTotal += read
                                if (readTotal - lastReported >= PROGRESS_STEP_BYTES) {
                                    lastReported = readTotal
                                    _status.value = BackendStatus.Downloading(
                                        progress = if (total > 0L) {
                                            (readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                        } else {
                                            0f
                                        },
                                        text = localText(R.string.engine_downloading_190, spec.displayName, formatMb(readTotal)),
                                    )
                                }
                            }
                        }
                    }
                }
                if (temp.length() <= MIN_MODEL_BYTES) {
                    error(localText(R.string.engine_incomplete_translation_model_download))
                }
                val destination = modelFile
                if (destination.exists()) destination.delete()
                if (!temp.renameTo(destination)) {
                    temp.copyTo(destination, overwrite = true)
                    temp.delete()
                }
                _error.value = null
                _status.value = BackendStatus.Ready
            } catch (throwable: Throwable) {
                if (throwable is kotlinx.coroutines.CancellationException) {
                    _status.value = BackendStatus.NotConfigured
                    throw throwable
                }
                Log.w(TAG, "LiteRT model download failed", throwable)
                _error.value = throwable.message ?: localText(R.string.engine_could_not_download_translation_model)
                _status.value = BackendStatus.Error(_error.value ?: localText(R.string.engine_download_failed))
            } finally {
                temp.delete()
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
        File(modelDir, "${spec.fileName}.part").delete()
        refreshStatus()
    }

    suspend fun importFromUri(uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            modelDir.mkdirs()
            val temp = File(modelDir, "${spec.fileName}.part")
            temp.delete()
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output) }
            } ?: error(localText(R.string.engine_cannot_read_selected_file))
            if (temp.length() <= MIN_MODEL_BYTES) {
                temp.delete()
                error(localText(R.string.engine_select_a_valid_litert_lm_model))
            }
            val destination = modelFile
            if (destination.exists()) destination.delete()
            if (!temp.renameTo(destination)) {
                temp.copyTo(destination, overwrite = true)
                temp.delete()
            }
            release()
            _error.value = null
            _status.value = BackendStatus.Ready
        }.onFailure { throwable ->
            Log.w(TAG, "LiteRT model import failed", throwable)
            _error.value = throwable.message ?: localText(R.string.engine_could_not_import_translation_model)
            _status.value = BackendStatus.Error(_error.value ?: localText(R.string.engine_import_failed))
        }
    }

    fun deleteModel() {
        downloadJob?.cancel()
        downloadJob = null
        release()
        runCatching { modelFile.delete() }
        _error.value = null
        _status.value = BackendStatus.NotConfigured
    }

    override fun release() {
        runCatching { engine?.close() }
        engine = null
        refreshStatus()
    }

    private fun formatMb(bytes: Long): String =
        String.format(java.util.Locale.US, "%.0f MB", bytes / 1024f / 1024f)

    companion object {
        private const val TAG = "LiteRtTranslation"
        private const val USER_AGENT = "LocalLiveCaption/1.0 (Android)"
        private const val DOWNLOAD_BUFFER_BYTES = 256 * 1024
        private const val PROGRESS_STEP_BYTES = 4L * 1024L * 1024L
        private const val MIN_MODEL_BYTES = 200L * 1024L * 1024L
        private const val CONTEXT_TOKENS = 2048
        private const val MAX_INPUT_CHARS = 2000
        private const val SELECTED_MODEL_KEY = "selected_model"
        private val DEFAULT_THREADS =
            Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        val DEFAULT_SPEC = LiteRtModelSpec(
            id = "qwen3.5-0.8b-int8",
            displayName = "Qwen3.5-0.8B (INT8)",
            fileName = "Qwen3.5-0.8B_int8.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-0.8B/" +
                "resolve/main/Qwen3.5-0.8B_int8.litertlm",
            sizeBytes = 964_657_152L,
            descriptionRes = R.string.engine_0_8b_201_languages_recommended,
        )

        val QWEN_2B_SPEC = LiteRtModelSpec(
            id = "qwen3.5-2b-int8",
            displayName = "Qwen3.5-2B (INT8)",
            fileName = "Qwen3.5-2B_int8.litertlm",
            downloadUrl = "https://huggingface.co/litert-community/Qwen3.5-2B/" +
                "resolve/main/Qwen3.5-2B_int8.litertlm",
            sizeBytes = 2_119_843_840L,
            descriptionRes = R.string.engine_2b_higher_quality_more_memory,
        )

        val CATALOG: List<LiteRtModelSpec> = listOf(DEFAULT_SPEC, QWEN_2B_SPEC)
    }
}

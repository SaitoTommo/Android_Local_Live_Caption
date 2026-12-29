package com.localcaption.app.asr

import com.localcaption.app.R
import com.localcaption.app.localText

import android.util.Log
import com.localcaption.app.audio.AudioCaptureSource
import com.localcaption.app.audio.SessionWavRecorder
import com.localcaption.app.asr.smartturn.SemanticEndpointGate
import com.localcaption.app.asr.smartturn.SmartTurnStatus
import com.localcaption.app.asr.smartturn.SmartTurnTelemetry
import com.localcaption.app.asr.smartturn.SmartTurnOrtBackend
import com.localcaption.app.asr.smartturn.SmartTurnAnalyzer
import com.localcaption.app.data.model.AudioSourceType
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.data.repository.TranscriptionRepository
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Lifecycle of a [TranscriptionPipeline]. */
enum class TranscriptionState {
    IDLE,
    STARTING,
    RUNNING,
    STOPPING,
    STOPPED,
    ERROR,
}

/** Runtime inference backend & latency snapshot for verifying CPU vs NNAPI execution. */
data class InferenceTelemetry(
    val activeProvider: String = "cpu",
    val fellBackFromNnapi: Boolean = false,
    val lastInferenceMs: Long = 0L,
    val lastAudioMs: Long = 0L,
) {
    val lastRtf: Float
        get() = if (lastAudioMs > 0L && lastInferenceMs > 0L) {
            lastInferenceMs.toFloat() / lastAudioMs.toFloat()
        } else {
            0f
        }
}

/** Observable audio hand-off health, including chunks lost by the bounded channel. */
data class AudioPipelineDiagnostics(
    val capturedChunks: Long = 0L,
    val processedChunks: Long = 0L,
    val droppedChunks: Long = 0L,
    val lastVadMs: Long = 0L,
)

/**
 * A finalized caption emitted for the floating overlay / live view.
 *
 * @property segmentId database id of the persisted segment
 * @property speakerLabel detected speaker (`说话人 1`, ...) or `null`
 */
data class LiveCaption(
    val segmentId: Long,
    val sessionId: Long,
    val speakerLabel: String? = null,
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val isFinal: Boolean = true,
    /** Translation of [text] produced asynchronously by the selected backend, if any. */
    val translatedText: String? = null,
    /** Language code of [text] detected by the translation pipeline, e.g. `en`. */
    val sourceLanguage: String? = null,
) {
    /** `mm:ss` style start timestamp. */
    val timestamp: String
        get() {
            val totalSeconds = (startMs / 1000).coerceAtLeast(0)
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
        }
}

/**
 * End-to-end offline transcription pipeline:
 *
 * ```
 * AudioCaptureSource -> VadSegmenter -> SherpaAsrEngine + SpeakerDiarizer
 *                    -> TranscriptionRepository -> StateFlow/SharedFlow
 * ```
 *
 * Audio chunks are handed off through a bounded channel so the capture thread never
 * blocks on recognition. Recognition, diarization and database writes all happen on
 * the pipeline's worker coroutine, which keeps segments strictly ordered.
 */
class TranscriptionPipeline(
    private val repository: TranscriptionRepository,
    private val audioCaptureSource: AudioCaptureSource?,
    private val vadSegmenter: VadSegmenter,
    private val asrEngine: AsrEngine,
    private val speakerDiarizer: SpeakerDiarizer? = null,
    private val audioSourceType: AudioSourceType,
    private val semanticGate: SemanticEndpointGate? = null,
    private val sampleRate: Int = AudioCaptureSource.SAMPLE_RATE,
    private val wavOutputFile: File? = null,
    parentScope: CoroutineScope? = null,
    private val maxRecentCaptions: Int = DEFAULT_RECENT_CAPTIONS,
) : AutoCloseable {

    private val lifecycleLock = Any()

    private val pipelineJob = SupervisorJob(parentScope?.coroutineContext?.get(Job))
    private val scope = CoroutineScope(
        (parentScope?.coroutineContext ?: Dispatchers.Default) + pipelineJob,
    )

    private val _state = MutableStateFlow(TranscriptionState.IDLE)

    /** Current pipeline state. */
    val state: StateFlow<TranscriptionState> = _state.asStateFlow()

    private val _recentCaptions = MutableStateFlow<List<LiveCaption>>(emptyList())

    /** Rolling list of the most recent captions (newest last). */
    val recentCaptions: StateFlow<List<LiveCaption>> = _recentCaptions.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)

    /** Last pipeline error, if any. */
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)

    /** Smoothed live input level in `[0f, 1f]` for waveform UI indicators. */
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _telemetry = MutableStateFlow(InferenceTelemetry())

    /** Live execution provider (CPU / NNAPI) and per-segment latency telemetry. */
    val telemetry: StateFlow<InferenceTelemetry> = _telemetry.asStateFlow()

    private val _smartTurnTelemetry = MutableStateFlow(semanticGate?.telemetry ?: SmartTurnTelemetry())

    /** Smart Turn endpointing status plus actual provider and p50/p95 latency. */
    val smartTurnTelemetry: StateFlow<SmartTurnTelemetry> = _smartTurnTelemetry.asStateFlow()

    private val _diagnostics = MutableStateFlow(AudioPipelineDiagnostics())

    /** Audio capture/hand-off health, including dropped-channel counters. */
    val diagnostics: StateFlow<AudioPipelineDiagnostics> = _diagnostics.asStateFlow()

    private val capturedChunks = AtomicLong(0L)
    private val processedChunks = AtomicLong(0L)
    private val droppedChunks = AtomicLong(0L)
    private var lastDropLogAt = 0L

    @Volatile
    private var lastLevelUpdateMs: Long = 0L

    private val _captions = MutableSharedFlow<LiveCaption>(
        replay = 0,
        extraBufferCapacity = CAPTION_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Live caption stream; each emission is a finalized segment. */
    val captions: SharedFlow<LiveCaption> = _captions.asSharedFlow()

    @Volatile
    private var sessionId: Long = 0L

    @Volatile
    private var audioChannel: Channel<FloatArray>? = null

    @Volatile
    private var wavRecorder: SessionWavRecorder? = null

    @Volatile
    private var worker: Job? = null

    @Volatile
    private var closing = false

    /** `true` while audio is being captured and processed. */
    val isRunning: Boolean
        get() = _state.value == TranscriptionState.RUNNING

    /** Session id of the current/last run, `0` before the first start. */
    val currentSessionId: Long
        get() = sessionId

    /** Pre-loads the ASR engine before starting audio capture. */
    suspend fun warmUp(): Boolean {
        val ready = asrEngine.warmUp()
        _telemetry.update {
            it.copy(
                activeProvider = asrEngine.activeProvider,
                fellBackFromNnapi = asrEngine.fellBackFromNnapi,
            )
        }
        return ready
    }

    /**
     * Starts capturing audio and transcribing it into [sessionId].
     *
     * @return `true` when capture started; check [lastError] otherwise
     */
    fun start(sessionId: Long): Boolean {
        synchronized(lifecycleLock) {
            val current = _state.value
            val canStart = current == TranscriptionState.IDLE ||
                current == TranscriptionState.STOPPED ||
                current == TranscriptionState.ERROR
            if (closing || !canStart) {
                return false
            }

            _state.value = TranscriptionState.STARTING
            _lastError.value = null
            _recentCaptions.value = emptyList()
            _audioLevel.value = 0f
            this.sessionId = sessionId

            vadSegmenter.reset()
            semanticGate?.reset()
            speakerDiarizer?.reset()
            capturedChunks.set(0L)
            processedChunks.set(0L)
            droppedChunks.set(0L)
            _diagnostics.value = AudioPipelineDiagnostics()
            semanticGate?.let { _smartTurnTelemetry.value = it.telemetry }

            val channel = Channel<FloatArray>(
                capacity = AUDIO_CHANNEL_CAPACITY,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
                onUndeliveredElement = {
                    droppedChunks.incrementAndGet()
                    logDroppedChunk()
                },
            )
            audioChannel = channel

            val recorder = wavOutputFile?.let { file ->
                runCatching { SessionWavRecorder(file, sampleRate) }
                    .onFailure { Log.w(TAG, "Unable to open session WAV recorder at $file", it) }
                    .getOrNull()
            }
            wavRecorder = recorder

            val started = requireNotNull(audioCaptureSource).start { samples ->
                updateAudioLevel(samples)
                recorder?.append(samples)
                capturedChunks.incrementAndGet()
                val result = channel.trySend(samples)
                if (result.isFailure) {
                    droppedChunks.incrementAndGet()
                    logDroppedChunk()
                }
            }
            if (!started) {
                audioChannel = null
                channel.close()
                runCatching { recorder?.close() }
                wavRecorder = null
                _audioLevel.value = 0f
                _lastError.value = localText(R.string.audio_could_not_capture_audio_check_microphone_or)
                _state.value = TranscriptionState.ERROR
                return false
            }

            worker = scope.launch { runPipeline(channel) }
            return true
        }
    }

    /** Stops capture first, then closes the channel so every buffered segment finishes. */
    fun stop() {
        val channelToClose: Channel<FloatArray>?
        synchronized(lifecycleLock) {
            val current = _state.value
            if (current != TranscriptionState.RUNNING && current != TranscriptionState.STARTING) {
                return
            }
            _state.value = TranscriptionState.STOPPING
            channelToClose = audioChannel
            audioChannel = null
        }
        audioCaptureSource?.stop()
        _audioLevel.value = 0f
        channelToClose?.close()
        runCatching { wavRecorder?.close() }
        wavRecorder = null
    }

    private fun updateAudioLevel(samples: FloatArray) {
        if (samples.isEmpty()) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastLevelUpdateMs < AUDIO_LEVEL_INTERVAL_MS) return
        lastLevelUpdateMs = now

        var sumSquares = 0.0
        for (sample in samples) {
            sumSquares += (sample * sample).toDouble()
        }
        val rms = kotlin.math.sqrt(sumSquares / samples.size).toFloat()
        val normalized = (rms * 6.5f).coerceIn(0f, 1f)
        val previous = _audioLevel.value
        val smoothed = if (normalized >= previous) {
            previous * 0.35f + normalized * 0.65f
        } else {
            previous * 0.7f + normalized * 0.3f
        }
        _audioLevel.value = if (smoothed < 0.01f) 0f else smoothed
    }

    /** Suspends until the worker coroutine processed its final segment. */
    suspend fun awaitStopped() {
        worker?.join()
    }

    /** Releases native resources and cancels any in-flight work. */
    override fun close() {
        synchronized(lifecycleLock) {
            closing = true
        }
        stop()
        runCatching { asrEngine.close() }
        runCatching { speakerDiarizer?.close() }
        runCatching { semanticGate?.close() }
        runCatching { vadSegmenter.close() }
        pipelineJob.cancel()
    }

    /** File decoding suspends during inference so no samples are dropped. */
    internal suspend fun importAudio(
        sessionId: Long,
        chunks: Flow<FloatArray>,
        onCaption: suspend (LiveCaption) -> Unit,
    ) {
        check(audioCaptureSource == null && audioSourceType == AudioSourceType.LOCAL_FILE)
        this.sessionId = sessionId
        consume(chunks, onCaption)
    }

    private suspend fun consume(chunks: Flow<FloatArray>, onCaption: suspend (LiveCaption) -> Unit) {
        chunks.collect { chunk ->
            val vadStarted = System.nanoTime()
            val candidates = vadSegmenter.process(chunk)
            val vadMs = (System.nanoTime() - vadStarted) / 1_000_000L
            val finalSegments = semanticGate?.process(
                chunk = chunk,
                candidates = candidates,
                speechActive = vadSegmenter.isSpeechActive,
            ) ?: candidates
            processedChunks.incrementAndGet()
            publishDiagnostics(vadMs)
            publishSmartTurnTelemetry()
            for (segment in finalSegments) {
                processSegment(segment)?.let { onCaption(it) }
            }
        }
        // End of input: emit whatever VAD still holds.
        val flushedCandidates = vadSegmenter.flush()
        val flushed = semanticGate?.process(
            chunk = FloatArray(0),
            candidates = flushedCandidates,
            speechActive = false,
        ) ?: flushedCandidates
        for (segment in flushed) {
            processSegment(segment)?.let { onCaption(it) }
        }
        semanticGate?.flush()?.forEach { segment ->
            processSegment(segment)?.let { onCaption(it) }
        }
        publishSmartTurnTelemetry()
    }

    private suspend fun runPipeline(channel: Channel<FloatArray>) {
        _state.compareAndSet(TranscriptionState.STARTING, TranscriptionState.RUNNING)
        try {
            consume(channel.receiveAsFlow()) {}
            _state.value = TranscriptionState.STOPPED
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            Log.e(TAG, "Transcription pipeline failed", throwable)
            _lastError.value = throwable.message ?: throwable.javaClass.simpleName
            _state.value = TranscriptionState.ERROR
        } finally {
            synchronized(lifecycleLock) {
                if (audioChannel === channel) {
                    audioChannel = null
                }
            }
        }
    }

    private fun publishDiagnostics(vadMs: Long) {
        _diagnostics.value = AudioPipelineDiagnostics(
            capturedChunks = capturedChunks.get(),
            processedChunks = processedChunks.get(),
            droppedChunks = droppedChunks.get(),
            lastVadMs = vadMs,
        )
    }

    private fun publishSmartTurnTelemetry() {
        val gate = semanticGate ?: return
        val snapshot = gate.telemetry
        if (_smartTurnTelemetry.value != snapshot) {
            _smartTurnTelemetry.value = snapshot
        }
    }

    private fun logDroppedChunk() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastDropLogAt < 2_000L) return
        lastDropLogAt = now
        Log.w(
            TAG,
            "Audio channel backlog: dropped ${droppedChunks.get()} chunk(s) so far; " +
                "timestamps may drift. captured=${capturedChunks.get()}",
        )
    }

    private suspend fun processSegment(segment: SpeechSegment): LiveCaption? {
        if (segment.isEmpty) return null

        val speaker = runCatching { speakerDiarizer?.identify(segment) }
            .onFailure { Log.w(TAG, "Speaker diarization failed", it) }
            .getOrNull()

        val result = try {
            asrEngine.transcribe(segment.samples, sampleRate)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            if (audioSourceType == AudioSourceType.LOCAL_FILE) throw throwable
            Log.w(TAG, "Recognition failed for segment", throwable)
            _lastError.value = throwable.message ?: throwable.javaClass.simpleName
            AsrResult(text = "")
        }
        val text = result.text.trim()
        _telemetry.update {
            it.copy(
                activeProvider = asrEngine.activeProvider,
                fellBackFromNnapi = asrEngine.fellBackFromNnapi,
                lastInferenceMs = result.durationMs,
                lastAudioMs = segment.durationMs,
            )
        }
        if (text.isEmpty()) return null

        val speakerId = speaker?.let { identity ->
            runCatching { repository.getOrCreateSpeaker(sessionId, identity.label) }
                .onFailure { Log.w(TAG, "Unable to persist speaker ${identity.label}", it) }
                .getOrNull()
        }

        val segmentId = repository.addSegment(
            sessionId = sessionId,
            text = text,
            startMs = segment.startMs,
            endMs = segment.endMs,
            audioSource = audioSourceType,
            speakerId = speakerId,
        )

        val caption = LiveCaption(
            segmentId = segmentId,
            sessionId = sessionId,
            speakerLabel = speaker?.label,
            text = text,
            startMs = segment.startMs,
            endMs = segment.endMs,
        )
        _captions.emit(caption)
        _recentCaptions.update { previous ->
            (previous + caption).takeLast(maxRecentCaptions)
        }
        return caption
    }

    companion object {
        private const val TAG = "TranscriptionPipeline"
        private const val AUDIO_CHANNEL_CAPACITY = 512
        private const val CAPTION_BUFFER_CAPACITY = 64
        private const val AUDIO_LEVEL_INTERVAL_MS = 55L
        const val DEFAULT_RECENT_CAPTIONS = 60

        const val SEMANTIC_PRE_ROLL_RATIO = 0.30f

        /**
         * Builds a pipeline from user [settings] and the installed models. Missing
         * models do not fail construction: the pipeline falls back to the energy VAD
         * and simply yields no captions until the model is installed.
         */
        fun create(
            repository: TranscriptionRepository,
            settings: AppSettings,
            audioCaptureSource: AudioCaptureSource?,
            modelManager: ModelManager,
            wavOutputFile: File? = null,
            parentScope: CoroutineScope? = null,
        ): TranscriptionPipeline {
            val asrEngine = SherpaAsrEngine(
                modelType = settings.asrModel,
                modelDir = modelManager.modelDir(settings.asrModel),
                numThreads = settings.numThreads,
                defaultLanguage = settings.language,
                provider = settings.executionProvider,
                debug = settings.executionProvider == AppSettings.PROVIDER_NNAPI,
            )

            val sileroFile = modelManager.sileroVadFile()
            val smartTurnFile = modelManager.smartTurnModelFile()
            val smartTurnRuntimeAvailable = SmartTurnOrtBackend.isRuntimeAvailable()
            val semanticFilesReady = settings.semanticEndpointEnabled &&
                smartTurnFile != null &&
                smartTurnRuntimeAvailable &&
                sileroFile != null

            // Configure both detectors from the same session snapshot.
            val smartTurnAnalyzer = smartTurnFile
                ?.takeIf { semanticFilesReady }
                ?.let { file ->
                    SmartTurnAnalyzer(
                        runtime = SmartTurnOrtBackend(
                            modelFile = file,
                            preferNnapi = settings.smartTurnNnapiEnabled,
                        ),
                    )
                }
            val semanticBeforeVad = semanticFilesReady && smartTurnAnalyzer?.isAvailable == true
            val timing = settings.endpointTiming.sanitized()
            val maxSpeech = if (settings.semanticEndpointEnabled) timing.maxCueMs else settings.maxSegmentDurationMs

            val vadHandle = sileroFile?.let { modelFile ->
                SherpaOnnxBridge.createVad(
                    modelFile = modelFile,
                    sampleRate = AudioCaptureSource.SAMPLE_RATE,
                    silenceMs = if (semanticBeforeVad) timing.candidateMs else settings.vadSilenceMs,
                    maxSpeechMs = maxSpeech,
                    threshold = settings.vadThreshold,
                    numThreads = 1,
                )
            }

            val semanticStatus = when {
                !settings.semanticEndpointEnabled -> SmartTurnStatus.DISABLED
                smartTurnFile == null -> SmartTurnStatus.MODEL_MISSING
                !smartTurnRuntimeAvailable -> SmartTurnStatus.RUNTIME_MISSING
                sileroFile == null || vadHandle == null -> SmartTurnStatus.SILERO_MISSING
                smartTurnAnalyzer?.isAvailable != true -> SmartTurnStatus.FALLBACK
                else -> SmartTurnStatus.READY
            }
            val semanticUsable = semanticStatus == SmartTurnStatus.READY

            val vadSegmenter = VadSegmenter(
                sampleRate = AudioCaptureSource.SAMPLE_RATE,
                vadSilenceMs = if (semanticUsable) timing.candidateMs else settings.vadSilenceMs,
                maxSegmentDurationMs = maxSpeech,
                preRollSilenceRatio = if (semanticUsable) {
                    SEMANTIC_PRE_ROLL_RATIO
                } else {
                    settings.preRollSilenceRatio
                },
                vadHandle = vadHandle,
            )

            val semanticGate = SemanticEndpointGate(
                sampleRate = AudioCaptureSource.SAMPLE_RATE,
                evaluator = smartTurnAnalyzer,
                initialStatus = semanticStatus,
                maxSegmentDurationMs = maxSpeech,
                completionTimeoutMs = timing.timeoutMs,
                statusDetail = when (semanticStatus) {
                    SmartTurnStatus.MODEL_MISSING -> localText(R.string.audio_smart_turn_v3_2_is_not_installed)
                    SmartTurnStatus.RUNTIME_MISSING -> localText(R.string.audio_onnx_runtime_unavailable)
                    SmartTurnStatus.SILERO_MISSING -> localText(R.string.audio_install_silero_vad_to_use_smart_segmentation)
                    SmartTurnStatus.FALLBACK -> localText(R.string.audio_could_not_start_smart_turn)
                    else -> null
                },
            )

            val speakerDiarizer = if (settings.enableDiarization) {
                SpeakerDiarizer(
                    extractor = modelManager.speakerEmbeddingFile()?.let { modelFile ->
                        SherpaOnnxBridge.createSpeakerEmbeddingExtractor(
                            modelFile = modelFile,
                            numThreads = 1,
                        )
                    },
                    tracker = SpeakerClusterTracker(
                        threshold = settings.diarizationThreshold,
                    ),
                )
            } else {
                null
            }

            return TranscriptionPipeline(
                repository = repository,
                audioCaptureSource = audioCaptureSource,
                vadSegmenter = vadSegmenter,
                asrEngine = asrEngine,
                speakerDiarizer = speakerDiarizer,
                audioSourceType = settings.audioSource,
                semanticGate = semanticGate,
                wavOutputFile = wavOutputFile,
                parentScope = parentScope,
            )
        }
    }
}

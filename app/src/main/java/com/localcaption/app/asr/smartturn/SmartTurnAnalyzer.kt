package com.localcaption.app.asr.smartturn

/**
 * Decision produced by one Smart Turn inference.
 *
 * @property probability completion probability already produced by the model
 * @property complete `probability > 0.5`
 * @property featureMs time spent extracting Whisper log-mel features
 * @property inferenceMs time spent inside ONNX Runtime
 */
data class SmartTurnDecision(
    val probability: Float,
    val complete: Boolean,
    val featureMs: Long,
    val inferenceMs: Long,
    val activeProvider: String,
    val fellBackFromNnapi: Boolean,
)

/**
 * Runtime that evaluates the `[1, 80, 800]` feature tensor.
 *
 * Implementations own the ONNX session and must be safe to call from the pipeline
 * worker thread. [infer] returns the model's completion probability.
 */
interface SmartTurnRuntime : AutoCloseable {
    val isAvailable: Boolean
    val activeProvider: String
    val fellBackFromNnapi: Boolean
    fun infer(features: FloatArray): Float
    override fun close()
}

interface SmartTurnEvaluator : AutoCloseable {
    val isAvailable: Boolean
    val activeProvider: String?
    val fellBackFromNnapi: Boolean
    val lastError: String?
    fun analyze(samples: FloatArray): SmartTurnDecision?
    override fun close()
}

/**
 * Smart Turn v3.2 front-end: prepares the last eight seconds of the current turn,
 * pads the beginning with zeros when needed, computes official Whisper features and
 * runs the injected [SmartTurnRuntime].
 *
 * The analyzer is intentionally synchronous. Callers only invoke it when Silero
 * finishes an acoustic candidate, so a stale async result can never end a newer
 * utterance. The pipeline worker thread is the only caller.
 */
class SmartTurnAnalyzer(
    private val runtime: SmartTurnRuntime,
    private val featureExtractor: WhisperFeatureExtractor = WhisperFeatureExtractor(),
) : SmartTurnEvaluator {

    @Volatile
    override var lastError: String? = null
        private set

    override val isAvailable: Boolean
        get() = runtime.isAvailable

    override val activeProvider: String
        get() = runtime.activeProvider

    override val fellBackFromNnapi: Boolean
        get() = runtime.fellBackFromNnapi

    /**
     * Returns `null` when Smart Turn is unavailable or inference failed. Callers must
     * fail open and immediately emit the candidate instead of dropping captions.
     */
    override fun analyze(samples: FloatArray): SmartTurnDecision? {
        if (samples.isEmpty() || !runtime.isAvailable) return null

        val prepared = prepareTurnAudio(samples)
        val featureStarted = System.nanoTime()
        return try {
            val features = featureExtractor.extract(prepared)
            val featureMs = (System.nanoTime() - featureStarted) / 1_000_000L
            val inferenceStarted = System.nanoTime()
            val probability = runtime.infer(features)
            val inferenceMs = (System.nanoTime() - inferenceStarted) / 1_000_000L
            if (!probability.isFinite()) {
                lastError = "Smart Turn returned a non-finite probability"
                return null
            }
            val clamped = probability.coerceIn(0f, 1f)
            lastError = null
            SmartTurnDecision(
                probability = clamped,
                // Official code uses a strict `> 0.5`; do NOT apply sigmoid again.
                complete = clamped > COMPLETION_THRESHOLD,
                featureMs = featureMs,
                inferenceMs = inferenceMs,
                activeProvider = runtime.activeProvider,
                fellBackFromNnapi = runtime.fellBackFromNnapi,
            )
        } catch (throwable: Throwable) {
            lastError = throwable.message ?: throwable.javaClass.simpleName
            null
        }
    }

    /**
     * Official `truncate_audio_to_last_n_seconds`: keep the end, pad the beginning.
     * The fixed-size copy also isolates the extractor from caller buffer reuse.
     */
    internal fun prepareTurnAudio(samples: FloatArray): FloatArray {
        val output = FloatArray(WhisperFeatureExtractor.CHUNK_SAMPLES)
        if (samples.size >= WhisperFeatureExtractor.CHUNK_SAMPLES) {
            System.arraycopy(
                samples,
                samples.size - WhisperFeatureExtractor.CHUNK_SAMPLES,
                output,
                0,
                WhisperFeatureExtractor.CHUNK_SAMPLES,
            )
        } else {
            System.arraycopy(
                samples,
                0,
                output,
                WhisperFeatureExtractor.CHUNK_SAMPLES - samples.size,
                samples.size,
            )
        }
        return output
    }

    override fun close() {
        runCatching { runtime.close() }
    }

    companion object {
        const val COMPLETION_THRESHOLD = 0.5f
    }
}

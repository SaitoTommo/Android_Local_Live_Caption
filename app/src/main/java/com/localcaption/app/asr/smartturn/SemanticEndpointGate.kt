package com.localcaption.app.asr.smartturn

import com.localcaption.app.R
import com.localcaption.app.localText

import com.localcaption.app.asr.SpeechSegment
import kotlin.math.max
import kotlin.math.min

/** High level state of the semantic endpoint feature for the UI/telemetry. */
enum class SmartTurnStatus {
    /** User turned semantic endpointing off. */
    DISABLED,

    /** Semantic endpointing is on but the Smart Turn model is not installed. */
    MODEL_MISSING,

    /** Semantic endpointing is on but the ONNX Runtime Java/native bridge is absent. */
    RUNTIME_MISSING,

    /** Smart Turn is installed, but Silero VAD is missing so semantic mode cannot run. */
    SILERO_MISSING,

    /** Smart Turn was requested but initialization/inference failed; Silero path is used. */
    FALLBACK,

    /** Smart Turn initialized and is waiting for the first acoustic candidate. */
    READY,

    /** Smart Turn has produced at least one decision in this session. */
    RUNNING,
}

/**
 * Observable Smart Turn diagnostics.
 *
 * [activeProvider] is the ONNX Runtime **session** execution provider that was used for
 * the last successful inference. It is not a per-operator hardware placement report: an
 * NNAPI session may still execute some or all operators on CPU, and the ORT API does not
 * expose a delegate percentage here. It is `null` whenever Smart Turn is not running or
 * before the first successful inference, so the UI can never show `nnapi` for a
 * requested-but-unused accelerator.
 */
data class SmartTurnTelemetry(
    val status: SmartTurnStatus = SmartTurnStatus.DISABLED,
    val activeProvider: String? = null,
    val fellBackFromNnapi: Boolean = false,
    val candidateCount: Long = 0,
    val completedCount: Long = 0,
    val forcedCount: Long = 0,
    val timeoutCount: Long = 0,
    val failureCount: Long = 0,
    val passthroughCount: Long = 0,
    val lastProbability: Float? = null,
    val lastFeatureMs: Long = 0,
    val lastInferenceMs: Long = 0,
    val featureP50Ms: Long = 0,
    val featureP95Ms: Long = 0,
    val inferenceP50Ms: Long = 0,
    val inferenceP95Ms: Long = 0,
    val lastError: String? = null,
)

/**
 * Two-stage endpoint state machine:
 *
 * 1. [com.localcaption.app.asr.VadSegmenter] turns acoustic pauses into
 *    *candidate* segments.
 * 2. This gate asks Smart Turn whether the whole turn is semantically finished. An
 *    incomplete candidate is held (never sent to ASR); the next candidate is merged with
 *    the real inter-candidate audio and re-evaluated using the whole turn (the model
 *    itself only looks at the last 8 s).
 *
 * Safety rules:
 * - the configured silence timeout releases a held turn;
 * - the configured duration cap prevents unbounded buffering;
 * - stop/flush releases everything;
 * - any Smart Turn missing/init/inference failure passes through to the original
 *   Silero segmentation immediately (fail-open).
 *
 * The class is pure Kotlin (no Android/ONNX dependency) so the state machine is unit
 * tested on the JVM. Inference is synchronous and only happens on candidate boundaries.
 */
class SemanticEndpointGate(
    private val sampleRate: Int,
    private val evaluator: SmartTurnEvaluator? = null,
    initialStatus: SmartTurnStatus = SmartTurnStatus.DISABLED,
    private val statusDetail: String? = null,
    private val maxSegmentDurationMs: Int = DEFAULT_MAX_SEGMENT_MS,
    private val completionTimeoutMs: Int = DEFAULT_COMPLETION_TIMEOUT_MS,
    private val minSpeechDurationMs: Int = DEFAULT_MIN_SPEECH_MS,
) : AutoCloseable {

    private data class PendingTurn(
        val samples: FloatArray,
        val startSample: Long,
        val endSample: Long,
    )

    private val maxSegmentSamples: Int =
        ((sampleRate.toLong() * maxSegmentDurationMs) / 1000L).toInt().coerceAtLeast(sampleRate / 2)
    private val timeoutSamples: Long =
        ((sampleRate.toLong() * completionTimeoutMs) / 1000L).coerceAtLeast(1L)
    private val ring = SmartTurnAudioRing(max(sampleRate * 20, maxSegmentSamples + sampleRate * 8))

    private var pending: PendingTurn? = null
    private var processedSamples = 0L
    private var lastEmittedEndSample = 0L
    private var active = false

    /** A runtime failure is sticky across [reset]; a new session must not silently retry. */
    private var runtimeFailed = false
    private var runtimeFailureReason: String? = null

    private val featureLatencies = LongArray(LATENCY_WINDOW)
    private val inferenceLatencies = LongArray(LATENCY_WINDOW)
    private var featureLatencyCount = 0
    private var inferenceLatencyCount = 0
    private var featureLatencyIndex = 0
    private var inferenceLatencyIndex = 0

    private val initialTelemetry: SmartTurnTelemetry
    private var telemetryState: SmartTurnTelemetry

    init {
        val resolvedStatus = when {
            initialStatus == SmartTurnStatus.READY && evaluator?.isAvailable == true ->
                SmartTurnStatus.READY

            initialStatus == SmartTurnStatus.READY -> SmartTurnStatus.FALLBACK
            else -> initialStatus
        }
        active = resolvedStatus == SmartTurnStatus.READY ||
            resolvedStatus == SmartTurnStatus.RUNNING
        initialTelemetry = SmartTurnTelemetry(
            status = resolvedStatus,
            // Do not expose a session backend before the first successful inference:
            // an initialized NNAPI session may still run most operators on CPU.
            activeProvider = null,
            fellBackFromNnapi = false,
            lastError = if (resolvedStatus == SmartTurnStatus.FALLBACK) {
                statusDetail ?: evaluator?.lastError
            } else {
                statusDetail
            },
        )
        telemetryState = initialTelemetry
    }

    /** Latest diagnostics snapshot. */
    val telemetry: SmartTurnTelemetry
        get() = telemetryState

    /** `true` when Smart Turn is actually deciding endpoints in this session. */
    val isSemanticActive: Boolean
        get() = active

    /**
     * Feeds one captured audio chunk plus the acoustic candidates that [VadSegmenter]
     * produced while consuming it. Returns every final segment ready for ASR.
     */
    fun process(
        chunk: FloatArray,
        candidates: List<SpeechSegment>,
        speechActive: Boolean,
    ): List<SpeechSegment> {
        if (chunk.isNotEmpty()) {
            ring.append(chunk)
            processedSamples += chunk.size
        }
        val emitted = mutableListOf<SpeechSegment>()
        for (candidate in candidates) {
            if (candidate.isEmpty || candidate.samples.isEmpty()) continue
            if (!active) {
                telemetryState = telemetryState.copy(
                    passthroughCount = telemetryState.passthroughCount + 1,
                )
                emitAll(
                    emitted,
                    candidate.samples,
                    candidateStartSample(candidate),
                    candidateEndSample(candidate),
                )
            } else {
                handleCandidate(candidate, emitted)
            }
        }

        if (active && !speechActive) {
            val turn = pending
            if (turn != null && processedSamples - turn.endSample >= timeoutSamples) {
                emitAll(emitted, turn.samples, turn.startSample, turn.endSample)
                pending = null
                telemetryState = telemetryState.copy(
                    forcedCount = telemetryState.forcedCount + 1,
                    timeoutCount = telemetryState.timeoutCount + 1,
                )
            }
        }
        return emitted
    }

    /** Forces every held turn out. Call when capture stops. */
    fun flush(): List<SpeechSegment> {
        val emitted = mutableListOf<SpeechSegment>()
        val turn = pending ?: return emitted
        emitAll(emitted, turn.samples, turn.startSample, turn.endSample)
        pending = null
        telemetryState = telemetryState.copy(
            forcedCount = telemetryState.forcedCount + 1,
        )
        return emitted
    }

    /** Clears all per-session state without closing the ONNX session. */
    fun reset() {
        pending = null
        processedSamples = 0L
        lastEmittedEndSample = 0L
        ring.clear()
        featureLatencyCount = 0
        inferenceLatencyCount = 0
        featureLatencyIndex = 0
        inferenceLatencyIndex = 0
        val runtimeAvailable = evaluator?.isAvailable == true
        val runtimeUnavailable = runtimeFailed ||
            ((initialTelemetry.status == SmartTurnStatus.READY ||
                initialTelemetry.status == SmartTurnStatus.RUNNING) && !runtimeAvailable)
        active = !runtimeUnavailable &&
            runtimeAvailable &&
            (initialTelemetry.status == SmartTurnStatus.READY ||
                initialTelemetry.status == SmartTurnStatus.RUNNING)
        telemetryState = if (runtimeUnavailable) {
            initialTelemetry.copy(
                status = SmartTurnStatus.FALLBACK,
                activeProvider = null,
                lastError = runtimeFailureReason
                    ?: evaluator?.lastError
                    ?: localText(R.string.audio_smart_turn_runtime_unavailable),
            )
        } else {
            initialTelemetry
        }
    }

    override fun close() {
        pending = null
        active = false
        runCatching { evaluator?.close() }
    }

    private fun handleCandidate(candidate: SpeechSegment, emitted: MutableList<SpeechSegment>) {
        // A decoder buffer can contain both sides of a pause. Check timestamps
        // before merging, even if no intermediate silent buffer was observed.
        val held = pending
        if (held != null) {
            val paused = candidateStartSample(candidate) - held.endSample >= timeoutSamples
            val tooLong = candidateEndSample(candidate) - held.startSample > maxSegmentSamples
            if (paused || tooLong) {
                emitAll(emitted, held.samples, held.startSample, held.endSample)
                pending = null
                telemetryState = telemetryState.copy(
                    forcedCount = telemetryState.forcedCount + 1,
                    timeoutCount = telemetryState.timeoutCount + if (paused) 1 else 0,
                )
            }
        }
        telemetryState = telemetryState.copy(
            candidateCount = telemetryState.candidateCount + 1,
        )
        var candidateSamples = candidate.samples
        var candidateStart = candidateStartSample(candidate)
        val candidateEnd = candidateEndSample(candidate)
        val turn = pending

        if (turn == null) {
            val decision = evaluate(candidateSamples)
            if (decision == null) {
                failOpen(emitted, candidateSamples, candidateStart, candidateEnd)
                return
            }
            if (decision.complete) {
                emitAll(emitted, candidateSamples, candidateStart, candidateEnd)
                telemetryState = telemetryState.copy(
                    completedCount = telemetryState.completedCount + 1,
                )
            } else {
                storePending(candidateSamples, candidateStart, candidateEnd, emitted)
            }
            return
        }

        // Never duplicate audio that was already appended to the pending turn.
        if (candidateStart < turn.endSample) {
            val drop = (turn.endSample - candidateStart).toInt().coerceIn(0, candidateSamples.size)
            if (drop > 0) {
                candidateSamples = candidateSamples.copyOfRange(drop, candidateSamples.size)
                candidateStart += drop
            }
        }
        if (candidateSamples.isEmpty()) return

        val gapCount = (candidateStart - turn.endSample).coerceAtLeast(0L)
        val gap = if (gapCount > 0L) {
            ring.copyRange(turn.endSample, candidateStart)
                ?: FloatArray(gapCount.toInt().coerceAtMost(sampleRate * 4))
        } else {
            FloatArray(0)
        }
        val merged = FloatArray(turn.samples.size + gap.size + candidateSamples.size)
        System.arraycopy(turn.samples, 0, merged, 0, turn.samples.size)
        System.arraycopy(gap, 0, merged, turn.samples.size, gap.size)
        System.arraycopy(
            candidateSamples,
            0,
            merged,
            turn.samples.size + gap.size,
            candidateSamples.size,
        )
        val mergedStart = turn.startSample
        val mergedEnd = mergedStart + merged.size

        val decision = evaluate(merged)
        if (decision == null) {
            failOpen(emitted, merged, mergedStart, mergedEnd)
            pending = null
            return
        }
        if (decision.complete) {
            emitAll(emitted, merged, mergedStart, mergedEnd)
            pending = null
            telemetryState = telemetryState.copy(
                completedCount = telemetryState.completedCount + 1,
            )
        } else {
            storePending(merged, mergedStart, mergedEnd, emitted)
        }
    }

    private fun storePending(
        samples: FloatArray,
        startSample: Long,
        endSample: Long,
        emitted: MutableList<SpeechSegment>,
    ) {
        if (samples.size > maxSegmentSamples) {
            val first = samples.copyOfRange(0, maxSegmentSamples)
            emitPiece(emitted, first, startSample, startSample + maxSegmentSamples)
            val remainder = samples.copyOfRange(maxSegmentSamples, samples.size)
            pending = PendingTurn(
                samples = remainder,
                startSample = startSample + maxSegmentSamples,
                endSample = endSample,
            )
            telemetryState = telemetryState.copy(
                forcedCount = telemetryState.forcedCount + 1,
            )
        } else {
            pending = PendingTurn(samples, startSample, endSample)
        }
    }

    private fun evaluate(samples: FloatArray): SmartTurnDecision? {
        val decision = try {
            evaluator?.analyze(samples)
        } catch (throwable: Throwable) {
            null
        }
        if (decision == null) {
            active = false
            runtimeFailed = true
            runtimeFailureReason = evaluator?.lastError ?: localText(R.string.audio_smart_turn_inference_failed)
            telemetryState = telemetryState.copy(
                status = SmartTurnStatus.FALLBACK,
                failureCount = telemetryState.failureCount + 1,
                lastError = runtimeFailureReason,
            )
            return null
        }

        featureLatencies[featureLatencyIndex] = decision.featureMs
        inferenceLatencies[inferenceLatencyIndex] = decision.inferenceMs
        featureLatencyIndex = (featureLatencyIndex + 1) % LATENCY_WINDOW
        inferenceLatencyIndex = (inferenceLatencyIndex + 1) % LATENCY_WINDOW
        featureLatencyCount = min(LATENCY_WINDOW, featureLatencyCount + 1)
        inferenceLatencyCount = min(LATENCY_WINDOW, inferenceLatencyCount + 1)

        telemetryState = telemetryState.copy(
            status = SmartTurnStatus.RUNNING,
            activeProvider = decision.activeProvider,
            fellBackFromNnapi = decision.fellBackFromNnapi,
            lastProbability = decision.probability,
            lastFeatureMs = decision.featureMs,
            lastInferenceMs = decision.inferenceMs,
            featureP50Ms = percentile(featureLatencies, featureLatencyCount, 0.50),
            featureP95Ms = percentile(featureLatencies, featureLatencyCount, 0.95),
            inferenceP50Ms = percentile(inferenceLatencies, inferenceLatencyCount, 0.50),
            inferenceP95Ms = percentile(inferenceLatencies, inferenceLatencyCount, 0.95),
            lastError = null,
        )
        return decision
    }

    private fun failOpen(
        emitted: MutableList<SpeechSegment>,
        samples: FloatArray,
        startSample: Long,
        endSample: Long,
    ) {
        emitAll(emitted, samples, startSample, endSample)
        pending = null
        active = false
        runtimeFailed = true
        runtimeFailureReason = telemetryState.lastError ?: localText(R.string.audio_smart_turn_unavailable_using_pauses_to_split)
        telemetryState = telemetryState.copy(
            status = SmartTurnStatus.FALLBACK,
            lastError = runtimeFailureReason,
        )
    }

    private fun emitAll(
        emitted: MutableList<SpeechSegment>,
        samples: FloatArray,
        startSample: Long,
        endSample: Long,
    ) {
        var offset = 0
        while (offset < samples.size) {
            val count = min(maxSegmentSamples, samples.size - offset)
            val piece = if (offset == 0 && count == samples.size) {
                samples
            } else {
                samples.copyOfRange(offset, offset + count)
            }
            emitPiece(
                emitted = emitted,
                samples = piece,
                startSample = startSample + offset,
                endSample = startSample + offset + count,
            )
            offset += count
        }
    }

    private fun emitPiece(
        emitted: MutableList<SpeechSegment>,
        samples: FloatArray,
        startSample: Long,
        endSample: Long,
    ) {
        var start = startSample
        var offset = 0
        if (start < lastEmittedEndSample) {
            offset = (lastEmittedEndSample - start).toInt().coerceIn(0, samples.size)
            start += offset
        }
        val count = samples.size - offset
        if (count <= 0) return
        val durationMs = count.toLong() * 1000L / sampleRate
        if (durationMs < minSpeechDurationMs) return

        val actualEnd = (start + count).coerceAtMost(
            if (endSample > startSample) endSample else start + count,
        )
        val finalCount = (actualEnd - start).toInt().coerceIn(0, count)
        if (finalCount <= 0) return

        val piece = if (offset == 0 && finalCount == samples.size) {
            samples
        } else {
            samples.copyOfRange(offset, offset + finalCount)
        }
        emitted += SpeechSegment(
            samples = piece,
            startMs = start * 1000L / sampleRate,
            endMs = (start + finalCount) * 1000L / sampleRate,
            startSample = start,
            endSample = start + finalCount,
        )
        lastEmittedEndSample = max(lastEmittedEndSample, start + finalCount)
    }

    private fun candidateStartSample(candidate: SpeechSegment): Long =
        if (candidate.startSample >= 0L) {
            candidate.startSample
        } else {
            candidate.startMs * sampleRate / 1000L
        }

    private fun candidateEndSample(candidate: SpeechSegment): Long =
        if (candidate.endSample >= 0L) {
            candidate.endSample
        } else {
            candidateStartSample(candidate) + candidate.samples.size
        }

    companion object {
        private const val DEFAULT_MAX_SEGMENT_MS = 10_000
        private const val DEFAULT_COMPLETION_TIMEOUT_MS = 3_000
        private const val DEFAULT_MIN_SPEECH_MS = 250
        private const val LATENCY_WINDOW = 64

        private fun percentile(values: LongArray, count: Int, fraction: Double): Long {
            if (count <= 0) return 0L
            val sorted = values.copyOf(count).also { it.sort() }
            val index = ((count - 1) * fraction).toInt().coerceIn(0, count - 1)
            return sorted[index]
        }
    }
}

/** Fixed-capacity rolling buffer for joining candidates with their real silence gap. */
private class SmartTurnAudioRing(capacity: Int) {

    private val buffer = FloatArray(capacity.coerceAtLeast(1))
    private var totalWritten = 0L

    fun append(samples: FloatArray) {
        val cap = buffer.size
        if (samples.size >= cap) {
            System.arraycopy(samples, samples.size - cap, buffer, 0, cap)
            totalWritten += samples.size
            return
        }
        val startIdx = (totalWritten % cap).toInt()
        val first = min(samples.size, cap - startIdx)
        System.arraycopy(samples, 0, buffer, startIdx, first)
        val second = samples.size - first
        if (second > 0) {
            System.arraycopy(samples, first, buffer, 0, second)
        }
        totalWritten += samples.size
    }

    /** Drops every retained sample so a new session can never read a previous turn. */
    fun clear() {
        buffer.fill(0f)
        totalWritten = 0L
    }

    fun copyRange(fromSample: Long, toSample: Long): FloatArray? {
        if (toSample <= fromSample) return null
        val earliest = (totalWritten - buffer.size).coerceAtLeast(0L)
        val safeFrom = fromSample.coerceAtLeast(earliest)
        val safeTo = toSample.coerceAtMost(totalWritten)
        val count = (safeTo - safeFrom).toInt()
        if (count <= 0) return null

        val out = FloatArray(count)
        val cap = buffer.size
        val startIdx = (safeFrom % cap).toInt()
        val first = min(count, cap - startIdx)
        System.arraycopy(buffer, startIdx, out, 0, first)
        val second = count - first
        if (second > 0) {
            System.arraycopy(buffer, 0, out, first, second)
        }
        return out
    }
}

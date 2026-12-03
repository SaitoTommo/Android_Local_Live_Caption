package com.localcaption.app.asr.smartturn

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bit-for-bit compatible port of Pipecat's `_whisper_features.py` used by Smart Turn v3.
 *
 * The official model does **not** consume raw PCM. It expects an `[1, 80, 800]`
 * float32 log-mel tensor produced by the Whisper feature extractor:
 *
 * - Slaney mel scale, 80 filters, 16 kHz, n_fft 400, hop 160
 * - periodic Hann window and reflect padding
 * - waveform zero-mean/unit-variance normalization with `eps = 1e-7`
 * - log10, `max(log, max-8)`, then `(x + 4) / 4`
 *
 * The reference Python implementation is CPU/float64 for the spectrogram and
 * float32 for the waveform normalization. This port follows the same split. The
 * mixed-radix FFT is a direct implementation of the 400-point DFT (no zero padded
 * 512-point approximation) so the frequency bins are identical to numpy's `rfft`.
 *
 * Source (BSD-2-Clause, Daily/pipecat):
 * https://github.com/pipecat-ai/pipecat/blob/main/src/pipecat/audio/turn/smart_turn/_whisper_features.py
 *
 * Not thread-safe: the scratch buffers are reused between calls.
 */
class WhisperFeatureExtractor {

    private val scratchRe: Array<DoubleArray> = DEPTH_SIZES.map { DoubleArray(it) }.toTypedArray()
    private val scratchIm: Array<DoubleArray> = DEPTH_SIZES.map { DoubleArray(it) }.toTypedArray()
    private val frameRe = DoubleArray(CHUNK_SAMPLES)
    private val frameIm = DoubleArray(CHUNK_SAMPLES)
    private val padded = DoubleArray(CHUNK_SAMPLES + N_FFT)
    private val power = DoubleArray(N_FFT / 2 + 1)
    private val logMel = DoubleArray(N_MELS * N_FRAMES)

    /**
     * Computes the `[80, 800]` feature matrix for [audio] (row-major, mel first).
     *
     * Short input is zero-padded at the **end** and long input is truncated to the
     * **leading** 8 seconds, matching the official
     * `compute_whisper_log_mel_features` helper. Smart Turn's analyzer performs the
     * "keep the last 8 seconds / pad at the beginning" step before calling this.
     */
    fun extract(audio: FloatArray, doNormalize: Boolean = true): FloatArray {
        require(audio.isNotEmpty()) { "audio must not be empty" }

        // 1. Fixed 128000-sample window, exactly like the official helper.
        val normalized = FloatArray(CHUNK_SAMPLES)
        if (audio.size >= CHUNK_SAMPLES) {
            System.arraycopy(audio, 0, normalized, 0, CHUNK_SAMPLES)
        } else {
            System.arraycopy(audio, 0, normalized, 0, audio.size)
        }

        // 2. Zero-mean / unit-variance in float32 (transformers normalizes the
        //    padded float32 buffer before the spectrogram promotes to float64).
        if (doNormalize) {
            var sum = 0.0
            for (value in normalized) sum += value.toDouble()
            val mean = (sum / CHUNK_SAMPLES).toFloat()
            var varianceSum = 0.0
            for (value in normalized) {
                val delta = value - mean
                varianceSum += delta.toDouble() * delta.toDouble()
            }
            val variance = (varianceSum / CHUNK_SAMPLES).toFloat()
            val denominator = sqrt(variance + NORM_EPS)
            for (index in normalized.indices) {
                normalized[index] = (normalized[index] - mean) / denominator
            }
        }

        // 3. Reflect padding of n_fft / 2 on both sides.
        val pad = N_FFT / 2
        for (index in 0 until pad) {
            padded[index] = normalized[pad - index].toDouble()
        }
        for (index in 0 until CHUNK_SAMPLES) {
            padded[pad + index] = normalized[index].toDouble()
        }
        for (index in 0 until pad) {
            padded[pad + CHUNK_SAMPLES + index] = normalized[CHUNK_SAMPLES - 2 - index].toDouble()
        }

        // 4. 801 centered frames, then drop the trailing frame -> 800.
        for (frameIndex in 0 until N_FRAMES) {
            val offset = frameIndex * HOP_LENGTH
            for (index in 0 until N_FFT) {
                frameRe[index] = padded[offset + index] * HANN_WINDOW[index]
                frameIm[index] = 0.0
            }
            fft(frameRe, frameIm)
            for (bin in power.indices) {
                val re = frameRe[bin]
                val im = frameIm[bin]
                power[bin] = re * re + im * im
            }
            for (mel in 0 until N_MELS) {
                var value = 0.0
                val filterOffset = mel * FREQUENCY_BINS
                for (bin in power.indices) {
                    value += MEL_FILTERS[filterOffset + bin] * power[bin]
                }
                logMel[mel * N_FRAMES + frameIndex] = log10(max(MEL_FLOOR, value))
            }
        }

        // 5. Global clamp/scale, using the max over the whole [80, 800] matrix.
        var maxValue = -Double.MAX_VALUE
        for (value in logMel) {
            if (value > maxValue) maxValue = value
        }
        val floor = maxValue - 8.0
        val result = FloatArray(logMel.size)
        for (index in logMel.indices) {
            val clamped = max(logMel[index], floor)
            result[index] = ((clamped + 4.0) / 4.0).toFloat()
        }
        return result
    }

    /**
     * In-place mixed-radix decimation-in-time FFT for the fixed 400-point transform.
     *
     * `400 = 2 * 2 * 2 * 2 * 5 * 5`, so every stage is a radix-2 or radix-5
     * butterfly. Input is real, but the complex array is used throughout for
     * clarity; only the first 201 bins are read afterwards.
     */
    private fun fft(re: DoubleArray, im: DoubleArray) {
        fftRecursive(re, im, 0, 1, N_FFT, frameRe, 0, frameIm, 0)
    }

    private fun fftRecursive(
        inputRe: DoubleArray,
        inputIm: DoubleArray,
        offset: Int,
        stride: Int,
        n: Int,
        outRe: DoubleArray,
        outOffset: Int,
        outIm: DoubleArray,
        depth: Int,
    ) {
        if (n == 1) {
            outRe[outOffset] = inputRe[offset]
            outIm[outOffset] = inputIm[offset]
            return
        }

        val radix = if (n % 2 == 0) 2 else 5
        val subSize = n / radix
        val childRe = scratchRe[depth]
        val childIm = scratchIm[depth]

        for (branch in 0 until radix) {
            fftRecursive(
                inputRe = inputRe,
                inputIm = inputIm,
                offset = offset + branch * stride,
                stride = stride * radix,
                n = subSize,
                outRe = childRe,
                outOffset = branch * subSize,
                outIm = childIm,
                depth = depth + 1,
            )
        }

        if (radix == 2) {
            val twiddles = TWIDDLE_2[n] ?: error("missing radix-2 twiddles for n=$n")
            for (k in 0 until subSize) {
                val z0r = childRe[k]
                val z0i = childIm[k]
                val wr = twiddles[2 * k]
                val wi = twiddles[2 * k + 1]
                val a = childRe[subSize + k]
                val b = childIm[subSize + k]
                val z1r = a * wr - b * wi
                val z1i = a * wi + b * wr
                outRe[outOffset + k] = z0r + z1r
                outIm[outOffset + k] = z0i + z1i
                outRe[outOffset + subSize + k] = z0r - z1r
                outIm[outOffset + subSize + k] = z0i - z1i
            }
            return
        }

        // radix 5
        val twiddles = TWIDDLE_5_N[n] ?: error("missing radix-5 twiddles for n=$n")
        for (k in 0 until subSize) {
            val zr0 = childRe[k]
            val zi0 = childIm[k]
            var zr1 = 0.0
            var zi1 = 0.0
            var zr2 = 0.0
            var zi2 = 0.0
            var zr3 = 0.0
            var zi3 = 0.0
            var zr4 = 0.0
            var zi4 = 0.0
            for (branch in 1 until 5) {
                val idx = (k * 5 + branch) * 2
                val wr = twiddles[idx]
                val wi = twiddles[idx + 1]
                val a = childRe[branch * subSize + k]
                val b = childIm[branch * subSize + k]
                val valueRe = a * wr - b * wi
                val valueIm = a * wi + b * wr
                when (branch) {
                    1 -> { zr1 = valueRe; zi1 = valueIm }
                    2 -> { zr2 = valueRe; zi2 = valueIm }
                    3 -> { zr3 = valueRe; zi3 = valueIm }
                    4 -> { zr4 = valueRe; zi4 = valueIm }
                }
            }

            for (output in 0 until 5) {
                var sumRe = zr0
                var sumIm = zi0
                var a = zr1
                var b = zi1
                var kernel = output % 5
                sumRe += a * W5_RE[kernel] - b * W5_IM[kernel]
                sumIm += a * W5_IM[kernel] + b * W5_RE[kernel]
                a = zr2
                b = zi2
                kernel = (2 * output) % 5
                sumRe += a * W5_RE[kernel] - b * W5_IM[kernel]
                sumIm += a * W5_IM[kernel] + b * W5_RE[kernel]
                a = zr3
                b = zi3
                kernel = (3 * output) % 5
                sumRe += a * W5_RE[kernel] - b * W5_IM[kernel]
                sumIm += a * W5_IM[kernel] + b * W5_RE[kernel]
                a = zr4
                b = zi4
                kernel = (4 * output) % 5
                sumRe += a * W5_RE[kernel] - b * W5_IM[kernel]
                sumIm += a * W5_IM[kernel] + b * W5_RE[kernel]
                outRe[outOffset + k + subSize * output] = sumRe
                outIm[outOffset + k + subSize * output] = sumIm
            }
        }
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK_SECONDS = 8
        const val CHUNK_SAMPLES = SAMPLE_RATE * CHUNK_SECONDS
        const val N_FFT = 400
        const val HOP_LENGTH = 160
        const val N_MELS = 80
        const val N_FRAMES = 800
        const val FREQUENCY_BINS = N_FFT / 2 + 1
        const val FEATURE_COUNT = N_MELS * N_FRAMES

        private const val NORM_EPS = 1e-7f
        private const val MEL_FLOOR = 1e-10
        private const val MEL_MIN_LOG_HZ = 1000.0
        private const val MEL_MIN_LOG_MEL = 15.0
        private val MEL_LOG_STEP = ln(6.4) / 27.0

        private val DEPTH_SIZES = intArrayOf(400, 200, 100, 50, 25, 5)

        private val HANN_WINDOW = DoubleArray(N_FFT) { index ->
            0.5 - 0.5 * cos(2.0 * PI * index / N_FFT)
        }

        private val MEL_FILTERS: DoubleArray = buildMelFilters()

        private val W5_RE = DoubleArray(5) { cos(-2.0 * PI * it / 5.0) }
        private val W5_IM = DoubleArray(5) { sin(-2.0 * PI * it / 5.0) }

        private val TWIDDLE_2: Map<Int, DoubleArray> = buildMap {
            for (n in listOf(400, 200, 100, 50)) {
                val subSize = n / 2
                val values = DoubleArray(subSize * 2)
                for (k in 0 until subSize) {
                    val angle = -2.0 * PI * k / n
                    values[2 * k] = cos(angle)
                    values[2 * k + 1] = sin(angle)
                }
                put(n, values)
            }
        }

        private val TWIDDLE_5_N: Map<Int, DoubleArray> = buildMap {
            for (n in listOf(25, 5)) {
                val subSize = n / 5
                val values = DoubleArray(subSize * 5 * 2)
                for (k in 0 until subSize) {
                    for (branch in 0 until 5) {
                        val angle = -2.0 * PI * branch * k / n
                        val idx = (k * 5 + branch) * 2
                        values[idx] = cos(angle)
                        values[idx + 1] = sin(angle)
                    }
                }
                put(n, values)
            }
        }

        private fun hertzToMelSlaney(frequency: Double): Double {
            if (frequency < MEL_MIN_LOG_HZ) return 3.0 * frequency / 200.0
            return MEL_MIN_LOG_MEL + ln(frequency / MEL_MIN_LOG_HZ) / MEL_LOG_STEP
        }

        private fun melToHertzSlaney(mel: Double): Double {
            if (mel < MEL_MIN_LOG_MEL) return 200.0 * mel / 3.0
            return MEL_MIN_LOG_HZ * kotlin.math.exp(MEL_LOG_STEP * (mel - MEL_MIN_LOG_MEL))
        }

        private fun buildMelFilters(): DoubleArray {
            val melMin = hertzToMelSlaney(0.0)
            val melMax = hertzToMelSlaney(SAMPLE_RATE / 2.0)
            val filterFreqs = DoubleArray(N_MELS + 2) { index ->
                melToHertzSlaney(melMin + (melMax - melMin) * index / (N_MELS + 1))
            }
            val diff = DoubleArray(N_MELS + 1) { index ->
                filterFreqs[index + 1] - filterFreqs[index]
            }
            val filters = DoubleArray(N_MELS * FREQUENCY_BINS)
            for (mel in 0 until N_MELS) {
                val enorm = 2.0 / (filterFreqs[mel + 2] - filterFreqs[mel])
                for (bin in 0 until FREQUENCY_BINS) {
                    val fftFreq = 8000.0 * bin / (FREQUENCY_BINS - 1)
                    // numpy: max(0, min(-slopes[:, :-2]/diff[:-1], slopes[:, 2:]/diff[1:]))
                    val downSlope = (fftFreq - filterFreqs[mel]) / diff[mel]
                    val upSlope = (filterFreqs[mel + 2] - fftFreq) / diff[mel + 1]
                    val value = max(0.0, min(downSlope, upSlope)) * enorm
                    filters[mel * FREQUENCY_BINS + bin] = value
                }
            }
            return filters
        }
    }
}

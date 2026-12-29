package com.localcaption.app.audio

import com.localcaption.app.R
import com.localcaption.app.localText

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Average across channels and across each output sample's time interval.
 * Integer phase carries fractional frames across decoder buffers without drift.
 */
internal class PcmConverter(
    private val rate: Int,
    private val channels: Int,
    private val floating: Boolean,
) {
    private val target = AudioCaptureSource.SAMPLE_RATE
    private var phase = 0
    private var sum = 0.0

    init {
        require(rate in 4000..384000 && channels in 1..32) { localText(R.string.audio_unsupported_sample_rate_or_channel_count) }
    }

    fun convert(buffer: ByteBuffer): FloatArray {
        buffer.order(ByteOrder.nativeOrder())
        val frameSize = channels * if (floating) 4 else 2
        require(buffer.remaining() % frameSize == 0) { localText(R.string.audio_incomplete_audio_data) }
        val frames = buffer.remaining() / frameSize
        val output = FloatArray(((phase + frames.toLong() * target) / rate).toInt())
        var index = 0
        repeat(frames) {
            var mono = 0.0
            repeat(channels) {
                mono += if (floating) buffer.float else buffer.short / 32768f
            }
            mono /= channels
            var remaining = target
            while (remaining > 0) {
                val weight = minOf(rate - phase, remaining)
                sum += mono * weight
                phase += weight
                remaining -= weight
                if (phase == rate) {
                    output[index++] = (sum / rate).toFloat().coerceIn(-1f, 1f)
                    sum = 0.0
                    phase = 0
                }
            }
        }
        return output
    }
}

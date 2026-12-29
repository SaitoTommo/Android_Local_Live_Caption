package com.localcaption.app

import com.localcaption.app.audio.PcmConverter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmConverterTest {
    private fun mono(count: Int) = ByteBuffer.allocate(count * 2).order(ByteOrder.nativeOrder()).apply {
        repeat(count) { putShort(8192) }
        flip()
    }

    @Test fun fractionalRateHasNoDriftAcrossBuffers() {
        val converter = PcmConverter(44100, 1, false)
        val samples = List(100) { converter.convert(mono(437)) } + listOf(converter.convert(mono(400)))
        assertEquals(16000, samples.sumOf { it.size })
        samples.forEach { assertArrayEquals(FloatArray(it.size) { 0.25f }, it, 1e-6f) }
    }

    @Test fun mixesStereoAndCarriesPartialFrame() {
        val converter = PcmConverter(48000, 2, true)
        val stereo = ByteBuffer.allocate(24).order(ByteOrder.nativeOrder())
        repeat(3) { stereo.putFloat(0.75f).putFloat(-0.25f) }
        stereo.flip()
        stereo.limit(8)
        assertEquals(0, converter.convert(stereo).size)
        stereo.limit(24)
        assertArrayEquals(floatArrayOf(0.25f), converter.convert(stereo), 1e-6f)
    }

    @Test fun upsamplesPhoneRecording() {
        assertArrayEquals(floatArrayOf(0.25f, 0.25f), PcmConverter(8000, 1, false).convert(mono(1)), 0f)
    }
}

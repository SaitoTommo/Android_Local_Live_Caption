package com.localcaption.app

import com.localcaption.app.asr.smartturn.SmartTurnAnalyzer
import com.localcaption.app.asr.smartturn.SmartTurnRuntime
import com.localcaption.app.asr.smartturn.WhisperFeatureExtractor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartTurnAnalyzerTest {

    private class FakeRuntime(
        var probability: Float = 0.75f,
        override var isAvailable: Boolean = true,
        var fail: Boolean = false,
    ) : SmartTurnRuntime {
        var lastFeatures: FloatArray? = null
        override val activeProvider: String = "cpu"
        override val fellBackFromNnapi: Boolean = false

        override fun infer(features: FloatArray): Float {
            lastFeatures = features
            if (fail) error("boom")
            return probability
        }

        override fun close() = Unit
    }

    @Test
    fun `prepares last eight seconds and pads the beginning with zeros`() {
        val extractor = WhisperFeatureExtractor()
        val analyzer = SmartTurnAnalyzer(FakeRuntime(), extractor)
        val input = FloatArray(16_000) { it.toFloat() }
        val prepared = analyzer.prepareTurnAudio(input)

        assertEquals(WhisperFeatureExtractor.CHUNK_SAMPLES, prepared.size)
        val pad = WhisperFeatureExtractor.CHUNK_SAMPLES - input.size
        for (index in 0 until pad) {
            assertEquals(0f, prepared[index], 0f)
        }
        assertArrayEquals(input, prepared.copyOfRange(pad, prepared.size), 0f)
    }

    @Test
    fun `truncates to the last eight seconds`() {
        val analyzer = SmartTurnAnalyzer(FakeRuntime())
        val input = FloatArray(WhisperFeatureExtractor.CHUNK_SAMPLES + 16_000) { index ->
            if (index < 16_000) -1f else index.toFloat()
        }
        val prepared = analyzer.prepareTurnAudio(input)
        assertEquals(WhisperFeatureExtractor.CHUNK_SAMPLES, prepared.size)
        assertEquals(16_000f, prepared[0], 0f)
        assertEquals(
            (WhisperFeatureExtractor.CHUNK_SAMPLES + 15_999).toFloat(),
            prepared.last(),
            0f,
        )
    }

    @Test
    fun `uses the official strict greater than 0_5 threshold`() {
        val runtime = FakeRuntime(probability = 0.5001f)
        val analyzer = SmartTurnAnalyzer(runtime)
        val decision = analyzer.analyze(FloatArray(1_600) { 0.1f })
        assertNotNull(decision)
        assertTrue(decision!!.complete)
        assertEquals(0.5001f, decision.probability, 0f)

        runtime.probability = 0.5f
        assertFalse(analyzer.analyze(FloatArray(1_600) { 0.1f })!!.complete)
    }

    @Test
    fun `runs the runtime with 80x800 features and clamps probability`() {
        val runtime = FakeRuntime(probability = 1.4f)
        val analyzer = SmartTurnAnalyzer(runtime)
        val decision = analyzer.analyze(FloatArray(1_600) { 0.1f })
        assertNotNull(decision)
        assertEquals(WhisperFeatureExtractor.FEATURE_COUNT, runtime.lastFeatures?.size)
        assertEquals(1f, decision!!.probability, 0f)
        assertTrue(decision.complete)
        assertTrue(decision.featureMs >= 0L)
        assertTrue(decision.inferenceMs >= 0L)
    }

    @Test
    fun `runtime failure fails open with null and records the error`() {
        val runtime = FakeRuntime(fail = true)
        val analyzer = SmartTurnAnalyzer(runtime)
        assertNull(analyzer.analyze(FloatArray(1_600) { 0.1f }))
        assertEquals("boom", analyzer.lastError)
    }

    @Test
    fun `unavailable runtime never runs inference`() {
        val runtime = FakeRuntime(isAvailable = false)
        val analyzer = SmartTurnAnalyzer(runtime)
        assertNull(analyzer.analyze(FloatArray(1_600) { 0.1f }))
        assertNull(runtime.lastFeatures)
    }
}

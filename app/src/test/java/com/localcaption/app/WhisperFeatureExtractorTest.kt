package com.localcaption.app

import com.localcaption.app.asr.smartturn.WhisperFeatureExtractor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Golden tests for the Pipecat Whisper feature extractor.
 *
 * Fixtures in `src/test/resources/smartturn/` were generated with the *official*
 * Pipecat `_whisper_features.py` (BSD-2-Clause, fetched from
 * https://raw.githubusercontent.com/pipecat-ai/pipecat/main/src/pipecat/audio/turn/smart_turn/_whisper_features.py)
 * and the official model ONNX file pinned at revision
 * f766f81d3cfdf7737ac64aad813d91bbfd56bf93 (SHA-256
 * 2bb026316b14a660486a75b1733cd3fbab8c2fd0314dc9af7be49f8cca967e4f).
 * The `*.f32` files are little-endian float32; `.features.f32` is the official
 * `[80, 800]` row-major output. See `manifest.json` for hashes and probabilities.
 */
class WhisperFeatureExtractorTest {

    private val extractor = WhisperFeatureExtractor()

    private fun resourceFloats(name: String): FloatArray {
        val bytes = javaClass.getResourceAsStream("/smartturn/$name")?.use { it.readBytes() }
            ?: error("missing fixture /smartturn/$name")
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buffer.float }
    }

    private fun assertFeaturesMatch(name: String, tolerance: Float = 1e-3f) {
        val audio = resourceFloats("$name.f32")
        val expected = resourceFloats("$name.features.f32")
        val actual = extractor.extract(audio)
        assertEquals(WhisperFeatureExtractor.FEATURE_COUNT, actual.size)
        assertEquals(WhisperFeatureExtractor.FEATURE_COUNT, expected.size)

        var maxDiff = 0f
        var sumDiff = 0.0
        for (index in actual.indices) {
            val diff = kotlin.math.abs(actual[index] - expected[index])
            if (diff > maxDiff) maxDiff = diff
            sumDiff += diff
        }
        val meanDiff = sumDiff / actual.size
        assertTrue(
            "$name max diff $maxDiff (mean $meanDiff) exceeded $tolerance",
            maxDiff <= tolerance,
        )
    }

    @Test
    fun `matches official features for silence`() {
        assertFeaturesMatch("silence")
    }

    @Test
    fun `matches official features for real speech`() {
        assertFeaturesMatch("speech_full")
    }

    @Test
    fun `matches official features for an incomplete early utterance`() {
        assertFeaturesMatch("speech_early")
    }

    @Test
    fun `matches official features for a synthetic chirp mixture`() {
        assertFeaturesMatch("synthetic")
    }

    @Test
    fun `short input is zero padded at the end like the official helper`() {
        val shortTone = resourceFloats("short_tone.f32")
        val expected = resourceFloats("short_tone.features.f32")
        val actual = extractor.extract(shortTone)
        var maxDiff = 0f
        for (index in actual.indices) {
            maxDiff = kotlin.math.max(maxDiff, kotlin.math.abs(actual[index] - expected[index]))
        }
        assertTrue("max diff was $maxDiff", maxDiff <= 1e-3f)
    }

    @Test
    fun `long input is truncated to the leading eight seconds`() {
        val synthetic = resourceFloats("synthetic.f32")
        val extended = synthetic + FloatArray(16_000) { 0.5f }
        val expected = resourceFloats("synthetic.features.f32")
        val actual = extractor.extract(extended)
        var maxDiff = 0f
        for (index in actual.indices) {
            maxDiff = kotlin.math.max(maxDiff, kotlin.math.abs(actual[index] - expected[index]))
        }
        assertTrue("max diff was $maxDiff", maxDiff <= 1e-3f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `empty audio is rejected`() {
        extractor.extract(FloatArray(0))
    }
}

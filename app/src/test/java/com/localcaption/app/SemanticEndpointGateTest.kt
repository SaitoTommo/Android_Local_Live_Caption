package com.localcaption.app

import com.localcaption.app.asr.SpeechSegment
import com.localcaption.app.asr.smartturn.SemanticEndpointGate
import com.localcaption.app.asr.smartturn.SmartTurnDecision
import com.localcaption.app.asr.smartturn.SmartTurnEvaluator
import com.localcaption.app.asr.smartturn.SmartTurnStatus
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticEndpointGateTest : LocalizedTest() {

    private val sampleRate = 16_000

    private class FakeEvaluator(
        private val results: MutableList<Float?> = mutableListOf(),
    ) : SmartTurnEvaluator {
        var calls = 0
        val inputs = mutableListOf<FloatArray>()

        override var isAvailable: Boolean = true
        override val activeProvider: String = "cpu"
        override val fellBackFromNnapi: Boolean = false
        override var lastError: String? = null

        override fun analyze(samples: FloatArray): SmartTurnDecision? {
            calls++
            inputs += samples.copyOf()
            val probability = if (results.isEmpty()) 0.1f else results.removeAt(0)
            if (probability == null) {
                lastError = "forced failure"
                return null
            }
            return SmartTurnDecision(
                probability = probability,
                complete = probability > 0.5f,
                featureMs = 3L,
                inferenceMs = 7L,
                activeProvider = activeProvider,
                fellBackFromNnapi = false,
            )
        }

        override fun close() = Unit
    }

    private fun tone(durationMs: Int, amplitude: Float = 0.2f): FloatArray {
        val count = sampleRate * durationMs / 1000
        return FloatArray(count) { index ->
            (amplitude * sin(2.0 * PI * 440.0 * index / sampleRate)).toFloat()
        }
    }

    private fun candidate(
        samples: FloatArray,
        startSample: Long,
    ): SpeechSegment = SpeechSegment(
        samples = samples,
        startMs = startSample * 1000L / sampleRate,
        endMs = (startSample + samples.size) * 1000L / sampleRate,
        startSample = startSample,
        endSample = startSample + samples.size,
    )

    private fun gate(evaluator: SmartTurnEvaluator): SemanticEndpointGate =
        SemanticEndpointGate(
            sampleRate = sampleRate,
            evaluator = evaluator,
            initialStatus = SmartTurnStatus.READY,
        )

    private fun shortGate(evaluator: FakeEvaluator) = SemanticEndpointGate(
        sampleRate, evaluator, SmartTurnStatus.READY, maxSegmentDurationMs = 6000, completionTimeoutMs = 700,
    )

    @Test
    fun `shared gate releases incomplete speech after 700 ms of silence`() {
        val gate = shortGate(FakeEvaluator())
        val first = tone(1000)
        assertTrue(gate.process(first, listOf(candidate(first, 0)), false).isEmpty())
        assertTrue(gate.process(tone(699, 0f), emptyList(), false).isEmpty())
        val emitted = gate.process(tone(1, 0f), emptyList(), false)
        assertEquals(1000L, emitted.single().endMs)
        assertEquals(1L, gate.telemetry.timeoutCount)
        assertTrue(gate.flush().isEmpty())
    }

    @Test
    fun `shared gate preserves a pause inside a single decoded packet`() {
        val gate = shortGate(FakeEvaluator(mutableListOf(0.1f, 0.9f)))
        val speech = tone(1000)
        val packet = speech + tone(800, 0f) + speech
        val cues = gate.process(packet, listOf(candidate(speech, 0), candidate(speech, 28800)), false)
        assertEquals(listOf(0L, 1800L), cues.map { it.startMs })
        assertEquals(listOf(1000L, 2800L), cues.map { it.endMs })
        assertEquals(SmartTurnStatus.RUNNING, gate.telemetry.status)
        assertEquals(2L, gate.telemetry.candidateCount)
    }

    @Test
    fun `shared gate prefers previous pause over cutting through words at six seconds`() {
        val gate = shortGate(FakeEvaluator())
        val speech = tone(3200)
        val gap = tone(300, 0f)
        val cues = gate.process(speech + gap + speech,
            listOf(candidate(speech, 0), candidate(speech, 56000)), false) + gate.flush()
        assertEquals(listOf(3200L, 6700L), cues.map { it.endMs })
        assertEquals(3500L, cues.last().startMs)
        cues.forEach { assertArrayEquals(speech, it.samples, 0f) }
    }

    @Test
    fun `shared gate still joins short hesitations when semantic turn is incomplete`() {
        val gate = shortGate(FakeEvaluator(mutableListOf(0.1f, 0.9f)))
        val speech = tone(1000)
        val packet = speech + tone(300, 0f) + speech
        val cues = gate.process(packet, listOf(candidate(speech, 0), candidate(speech, 20800)), false)
        assertArrayEquals(packet, cues.single().samples, 0f)
    }

    @Test
    fun `complete first candidate is emitted immediately`() {
        val evaluator = FakeEvaluator(mutableListOf(0.9f))
        val gate = gate(evaluator)
        val first = tone(1_000)

        val emitted = gate.process(first, listOf(candidate(first, 0L)), speechActive = false)

        assertEquals(1, emitted.size)
        assertEquals(0L, emitted.single().startMs)
        assertEquals(1_000L, emitted.single().endMs)
        assertEquals(1, evaluator.calls)
        assertEquals(1L, gate.telemetry.completedCount)
        assertFalse(gate.telemetry.status == SmartTurnStatus.FALLBACK)
    }

    @Test
    fun `incomplete turn is merged with real gap and re-evaluated on next pause`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f, 0.9f))
        val gate = gate(evaluator)
        val first = tone(1_000)
        val gap = FloatArray(sampleRate)
        val second = tone(1_000)

        assertTrue(gate.process(first, listOf(candidate(first, 0L)), false).isEmpty())
        assertTrue(gate.process(gap, emptyList(), false).isEmpty())
        val emitted = gate.process(second, listOf(candidate(second, 32_000L)), false)

        assertEquals(1, emitted.size)
        val segment = emitted.single()
        assertEquals(0L, segment.startMs)
        assertEquals(3_000L, segment.endMs)
        assertEquals(48_000, segment.samples.size)
        assertEquals(2, evaluator.calls)
        assertEquals(48_000, evaluator.inputs[1].size)

        // The merged turn must contain the first candidate, the true silence gap, and
        // the second candidate exactly once (no duplicated sentence head).
        val expected = first + gap + second
        assertArrayEquals(expected, segment.samples, 0f)
    }

    @Test
    fun `continuous silence after an incomplete candidate force releases after three seconds`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f))
        val gate = gate(evaluator)
        val first = tone(1_000)
        val silence = FloatArray(sampleRate)

        assertTrue(gate.process(first, listOf(candidate(first, 0L)), false).isEmpty())
        var emitted = emptyList<SpeechSegment>()
        repeat(4) {
            val chunk = gate.process(silence, emptyList(), speechActive = false)
            if (chunk.isNotEmpty()) emitted = chunk
        }

        assertEquals(1, emitted.size)
        assertEquals(0L, emitted.single().startMs)
        assertEquals(1_000L, emitted.single().endMs)
        assertEquals(1L, gate.telemetry.timeoutCount)
        assertEquals(1L, gate.telemetry.forcedCount)
    }

    @Test
    fun `active speech prevents the silence timeout`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f))
        val gate = gate(evaluator)
        val first = tone(1_000)
        assertTrue(gate.process(first, listOf(candidate(first, 0L)), true).isEmpty())

        val silence = FloatArray(sampleRate)
        repeat(6) {
            assertTrue(gate.process(silence, emptyList(), speechActive = true).isEmpty())
        }
        val flushed = gate.flush()
        assertEquals(1, flushed.size)
        assertEquals(0L, gate.telemetry.timeoutCount)
    }

    @Test
    fun `internal max segment caps an unbounded incomplete turn`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f, 0.1f))
        val gate = gate(evaluator)
        val first = tone(6_000)
        val gap = FloatArray(8_000)
        val second = tone(5_500)

        assertTrue(gate.process(first, listOf(candidate(first, 0L)), false).isEmpty())
        assertTrue(gate.process(gap, emptyList(), false).isEmpty())
        val emitted = gate.process(second, listOf(candidate(second, 104_000L)), false)

        assertEquals(1, emitted.size)
        assertEquals(6_000L, emitted.single().endMs)
        assertArrayEquals(first, emitted.single().samples, 0f)
        assertEquals(1L, gate.telemetry.forcedCount)

        val tail = gate.flush()
        assertEquals(1, tail.size)
        assertEquals(6_500L, tail.single().startMs)
        assertArrayEquals(second, tail.single().samples, 0f)
        assertEquals(12_000L, tail.single().endMs)
        assertTrue(tail.single().startMs >= emitted.single().endMs)
    }

    @Test
    fun `flush releases a held turn`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f))
        val gate = gate(evaluator)
        val first = tone(1_000)
        assertTrue(gate.process(first, listOf(candidate(first, 0L)), false).isEmpty())

        val flushed = gate.flush()
        assertEquals(1, flushed.size)
        assertEquals(0L, flushed.single().startMs)
        assertTrue(gate.flush().isEmpty())
    }

    @Test
    fun `reset discards the held turn and clears counters`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f, 0.9f))
        val gate = gate(evaluator)
        val first = tone(1_000)
        gate.process(first, listOf(candidate(first, 0L)), false)

        gate.reset()

        assertTrue(gate.flush().isEmpty())
        assertEquals(0L, gate.telemetry.candidateCount)
        val second = tone(1_000)
        val emitted = gate.process(second, listOf(candidate(second, 0L)), false)
        assertEquals(1, emitted.size)
    }

    @Test
    fun `reset clears the audio ring so a new session cannot read old samples`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f, 0.1f, 0.9f))
        val gate = gate(evaluator)

        // Old session leaves a pending turn and real audio in the ring.
        val oldFirst = tone(1_000, amplitude = 0.2f)
        val oldGap = FloatArray(sampleRate)
        assertTrue(gate.process(oldFirst, listOf(candidate(oldFirst, 0L)), false).isEmpty())
        assertTrue(gate.process(oldGap, emptyList(), false).isEmpty())

        gate.reset()

        val newFirst = tone(500, amplitude = 0.05f)
        val newGap = FloatArray(sampleRate / 2)
        val second = tone(500, amplitude = 0.3f)
        assertTrue(gate.process(newFirst, listOf(candidate(newFirst, 0L)), false).isEmpty())
        assertTrue(gate.process(newGap, emptyList(), false).isEmpty())
        val emitted = gate.process(second, listOf(candidate(second, 16_000L)), false)

        assertEquals(1, emitted.size)
        val expected = newFirst + newGap + second
        assertEquals(3, evaluator.inputs.size)
        assertArrayEquals(expected, evaluator.inputs[2], 0f)
        assertArrayEquals(expected, emitted.single().samples, 0f)
        assertEquals(0L, emitted.single().startMs)
        assertEquals(1_500L, emitted.single().endMs)
    }

    @Test
    fun `reset after a runtime failure does not reactivate semantic gating`() {
        val evaluator = FakeEvaluator(mutableListOf(null, 0.9f))
        val gate = gate(evaluator)
        val first = tone(500)
        assertEquals(1, gate.process(first, listOf(candidate(first, 0L)), false).size)

        gate.reset()

        val second = tone(500)
        val emitted = gate.process(second, listOf(candidate(second, 0L)), false)
        assertEquals(1, emitted.size)
        assertEquals(1, evaluator.calls)
        assertFalse(gate.isSemanticActive)
        assertEquals(SmartTurnStatus.FALLBACK, gate.telemetry.status)
    }

    @Test
    fun `reset after the evaluator becomes unavailable stays in fallback`() {
        val evaluator = FakeEvaluator(mutableListOf(0.1f, 0.9f))
        val gate = gate(evaluator)
        val first = tone(500)
        assertTrue(gate.process(first, listOf(candidate(first, 0L)), false).isEmpty())

        evaluator.isAvailable = false
        gate.reset()

        val second = tone(500)
        val emitted = gate.process(second, listOf(candidate(second, 0L)), false)
        assertEquals(1, emitted.size)
        assertEquals(1, evaluator.calls)
        assertFalse(gate.isSemanticActive)
        assertEquals(SmartTurnStatus.FALLBACK, gate.telemetry.status)
    }

    @Test
    fun `inference failure fails open and later candidates bypass Smart Turn`() {
        val evaluator = FakeEvaluator(mutableListOf(null))
        val gate = gate(evaluator)
        val first = tone(1_000)
        val emitted = gate.process(first, listOf(candidate(first, 0L)), false)

        assertEquals(1, emitted.size)
        assertEquals(SmartTurnStatus.FALLBACK, gate.telemetry.status)
        assertEquals(1L, gate.telemetry.failureCount)
        assertFalse(gate.isSemanticActive)

        val second = tone(1_000)
        val passedThrough = gate.process(second, listOf(candidate(second, 16_000L)), false)
        assertEquals(1, passedThrough.size)
        assertEquals(1, evaluator.calls)
        assertEquals(1L, gate.telemetry.passthroughCount)
    }

    @Test
    fun `never runs inference for audio chunks without candidates`() {
        val evaluator = FakeEvaluator()
        val gate = gate(evaluator)
        repeat(100) {
            assertTrue(
                gate.process(FloatArray(1_600), emptyList(), speechActive = false).isEmpty(),
            )
        }
        assertEquals(0, evaluator.calls)
    }

    @Test
    fun `two complete utterances keep timestamps monotonic and non-overlapping`() {
        val evaluator = FakeEvaluator(mutableListOf(0.9f, 0.9f))
        val gate = gate(evaluator)
        val first = tone(1_000)
        val gap = FloatArray(sampleRate)
        val second = tone(1_000)

        val one = gate.process(first, listOf(candidate(first, 0L)), false).single()
        gate.process(gap, emptyList(), false)
        val two = gate.process(second, listOf(candidate(second, 32_000L)), false).single()

        assertTrue(two.startMs >= one.endMs)
        assertTrue(two.startSample >= one.endSample)
    }

    @Test
    fun `disabled gate passes candidates through without inference`() {
        val evaluator = FakeEvaluator()
        val gate = SemanticEndpointGate(
            sampleRate = sampleRate,
            evaluator = null,
            initialStatus = SmartTurnStatus.DISABLED,
        )
        val first = tone(500)
        val emitted = gate.process(first, listOf(candidate(first, 0L)), false)
        assertEquals(1, emitted.size)
        assertEquals(0, evaluator.calls)
        assertEquals(SmartTurnStatus.DISABLED, gate.telemetry.status)
    }
}

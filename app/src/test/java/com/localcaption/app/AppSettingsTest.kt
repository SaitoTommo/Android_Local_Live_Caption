package com.localcaption.app

import com.localcaption.app.asr.ModelManager
import com.localcaption.app.data.prefs.EndpointTiming
import com.localcaption.app.data.model.AudioSourceType
import com.localcaption.app.asr.smartturn.SmartTurnOrtBackend
import com.localcaption.app.data.prefs.AppSettings
import com.localcaption.app.data.prefs.sanitized
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsTest {

    @Test
    fun `semantic endpoint defaults on and NNAPI defaults off`() {
        val defaults = AppSettings.DEFAULTS
        assertTrue(defaults.semanticEndpointEnabled)
        assertFalse(defaults.smartTurnNnapiEnabled)
        assertEquals(AppSettings.PROVIDER_CPU, defaults.executionProvider)
    }

    @Test
    fun `vad threshold is clamped to the documented 0_20 to 0_90 range`() {
        assertEquals(0.20f, AppSettings(vadThreshold = 0.01f).sanitized().vadThreshold, 0f)
        assertEquals(0.90f, AppSettings(vadThreshold = 0.99f).sanitized().vadThreshold, 0f)
        assertEquals(0.63f, AppSettings(vadThreshold = 0.63f).sanitized().vadThreshold, 0f)
    }

    @Test
    fun `legacy hidden boundary values are preserved for upgrade and fallback`() {
        val legacy = AppSettings(
            vadSilenceMs = 1_700,
            preRollSilenceRatio = 0.77f,
            maxSegmentDurationMs = 17_000,
        ).sanitized()

        assertEquals(1_700, legacy.vadSilenceMs)
        assertEquals(0.77f, legacy.preRollSilenceRatio, 0f)
        assertEquals(17_000, legacy.maxSegmentDurationMs)
    }

    @Test
    fun `smart turn NNAPI is independent from the ASR execution provider`() {
        val asrNnapi = AppSettings(
            executionProvider = AppSettings.PROVIDER_NNAPI,
            smartTurnNnapiEnabled = false,
        ).sanitized()
        assertEquals(AppSettings.PROVIDER_NNAPI, asrNnapi.executionProvider)
        assertFalse(asrNnapi.smartTurnNnapiEnabled)

        val smartNnapi = AppSettings(
            executionProvider = AppSettings.PROVIDER_CPU,
            smartTurnNnapiEnabled = true,
        ).sanitized()
        assertEquals(AppSettings.PROVIDER_CPU, smartNnapi.executionProvider)
        assertTrue(smartNnapi.smartTurnNnapiEnabled)
    }

    @Test
    fun `smart turn catalog entry pins the official URL SHA and license`() {
        val spec = ModelManager.SMART_TURN_V3_2
        assertEquals(
            "https://huggingface.co/pipecat-ai/smart-turn-v3/resolve/" +
                "f766f81d3cfdf7737ac64aad813d91bbfd56bf93/smart-turn-v3.2-cpu.onnx",
            spec.downloadUrl,
        )
        assertEquals(
            "2bb026316b14a660486a75b1733cd3fbab8c2fd0314dc9af7be49f8cca967e4f",
            spec.sha256,
        )
        assertEquals("BSD-2-Clause", spec.license)
        assertFalse(spec.isAsrModel)
    }

    @Test
    fun `all sources share the same adjustable timing`() {
        val custom = EndpointTiming(340, 1250, 9000)
        for (source in AudioSourceType.entries) {
            val settings = AppSettings(audioSource = source, endpointTiming = custom).sanitized()
            assertEquals(custom, settings.endpointTiming)
        }
    }

    @Test
    fun `timing bounds keep timeout at least as long as candidate silence`() {
        assertEquals(EndpointTiming(900, 900, 2000), EndpointTiming(900, 300, 0).sanitized())
        assertEquals(EndpointTiming(100, 5000, 20000), EndpointTiming(-1, 9999, 30000).sanitized())
    }

    @Test
    fun `streaming sha256 matches a known digest`() {
        val file = java.io.File.createTempFile("smart-turn-sha", ".bin")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                SmartTurnOrtBackend.sha256(file),
            )
        } finally {
            file.delete()
        }
    }
}

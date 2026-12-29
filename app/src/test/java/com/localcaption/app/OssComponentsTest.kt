package com.localcaption.app

import com.localcaption.app.data.oss.OssCategory
import com.localcaption.app.data.oss.OssComponents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OssComponentsTest : LocalizedTest() {

    @Test
    fun `required directly integrated components are listed`() {
        val names = OssComponents.all.map { it.name }
        listOf(
            "sherpa-onnx",
            "ONNX Runtime",
            "Smart Turn v3.2 (smart-turn-v3.2-cpu.onnx)",
            "Silero VAD",
            "Pipecat Smart Turn v3.2",
            "Hugging Face Transformers (Whisper feature extractor reference)",
        ).forEach { required ->
            assertTrue("missing OSS entry: $required", names.any { it.contains(required) })
        }
    }

    @Test
    fun `every component has real project and license links`() {
        OssComponents.all.forEach { component ->
            assertTrue(component.name.isNotBlank())
            assertTrue(component.purpose.isNotBlank())
            assertTrue(component.licenseLabel.isNotBlank())
            assertTrue(
                "${component.name} source link is not https",
                component.sourceUrl.startsWith("https://"),
            )
            val licenseUrl = component.licenseUrl ?: component.sourceUrl
            assertTrue(
                "${component.name} license link is not https",
                licenseUrl.startsWith("https://"),
            )
        }
    }

    @Test
    fun `closed source ML Kit is not described as open source`() {
        val mlKit = OssComponents.all.single { it.name.contains("ML Kit") }
        assertTrue(mlKit.closedSource)
        assertEquals(OssCategory.CLOSED_SOURCE, mlKit.category)
        assertTrue(mlKit.licenseLabel.contains("Terms of Service"))
        assertFalse(mlKit.licenseLabel.contains("Apache"))
    }

    @Test
    fun `smart turn entries keep Daily BSD and Hugging Face Apache notices`() {
        val ported = OssComponents.all.single { it.name == "Pipecat Smart Turn v3.2" }
        val hf = OssComponents.all.single {
            it.name.contains("Hugging Face Transformers")
        }
        assertTrue(ported.licenseLabel.contains("BSD-2-Clause"))
        assertTrue(ported.notice?.contains("Daily") == true)
        assertTrue(ported.licenseText?.contains("Redistribution and use") == true)
        assertTrue(hf.licenseLabel.contains("Apache-2.0"))
        assertTrue(hf.notice?.contains("Hugging Face") == true)
    }

    @Test
    fun `component names are unique and all categories are used`() {
        val names = OssComponents.all.map { it.name }
        assertEquals(names.size, names.toSet().size)
        assertEquals(OssCategory.entries.size, OssComponents.all.map { it.category }.toSet().size)
    }
}

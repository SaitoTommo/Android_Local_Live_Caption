package com.localcaption.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.localcaption.app.asr.SherpaOnnxBridge
import com.localcaption.app.asr.ModelManager
import com.localcaption.app.asr.smartturn.SmartTurnAnalyzer
import com.localcaption.app.asr.smartturn.SmartTurnOrtBackend
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-device smoke tests for Smart Turn / ONNX Runtime / sherpa-onnx coexistence.
 *
 * The official 8.7 MB Smart Turn v3.2 model is bundled as a **test-only** asset
 * (`src/androidTest/assets`) so these tests do not depend on a prior app download.
 * They verify:
 *  - the ORT Java JNI bridge loads in the same process as sherpa-onnx's native ORT;
 *  - the official model loads and its input/output contract is validated;
 *  - a real inference returns a finite [0,1] probability;
 *  - NNAPI either runs or transparently falls back to CPU.
 *
 * They still require a physical device/emulator and are not claimed as run in the
 * development environment that produced this change.
 */
@RunWith(AndroidJUnit4::class)
class SmartTurnOrtInstrumentedTest {

    private lateinit var context: Context
    private lateinit var modelFile: File

    private fun readFloatAsset(name: String): FloatArray {
        val bytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open(name)
            .use { it.readBytes() }
        val buffer = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        return FloatArray(bytes.size / 4) { buffer.float }
    }

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        modelFile = File(context.cacheDir, "smart-turn-v3.2-cpu.onnx")
        if (!modelFile.isFile) {
            InstrumentationRegistry.getInstrumentation().context.assets
                .open("smart-turn-v3.2-cpu.onnx")
                .use { input ->
                    modelFile.outputStream().use { output -> input.copyTo(output) }
                }
        }
    }

    @Test
    fun ortRuntimeLoadsAlongsideSherpaNativeOrt() {
        assertTrue("ORT Java/native bridge failed to load", SmartTurnOrtBackend.isRuntimeAvailable())
        // Loading the sherpa classes with initialization also loads sherpa-onnx-jni and
        // its bundled libonnxruntime.so (1.28.2) into the same process.
        assertTrue("sherpa-onnx AAR is not available", SherpaOnnxBridge.isAvailable)
        assertTrue("sherpa-onnx VAD class is not available", SherpaOnnxBridge.isVadAvailable)
    }

    @Test
    fun officialModelLoadsAndProducesFiniteProbability() {
        SmartTurnOrtBackend.verifyModelFile(modelFile).getOrThrow()
        val backend = SmartTurnOrtBackend(modelFile, preferNnapi = false)
        val analyzer = SmartTurnAnalyzer(backend)
        try {
            assertTrue(backend.isAvailable)
            val decision = analyzer.analyze(FloatArray(16_000))
            assertNotNull("Smart Turn inference returned null", decision)
            assertTrue(
                "probability ${decision!!.probability} outside [0,1]",
                decision.probability in 0f..1f,
            )
            assertTrue(decision.inferenceMs >= 0L)
            assertTrue(decision.featureMs >= 0L)
            assertEquals(SmartTurnOrtBackend.PROVIDER_CPU, decision.activeProvider)
        } finally {
            analyzer.close()
        }
    }

    @Test
    fun officialModelMatchesOfficialPythonGoldenProbabilities() {
        val analyzer = SmartTurnAnalyzer(SmartTurnOrtBackend(modelFile, preferNnapi = false))
        try {
            // Golden values produced by the official Pipecat _whisper_features.py and the
            // official smart-turn-v3.2-cpu.onnx in Python (see test resources manifest).
            val early = analyzer.analyze(readFloatAsset("smartturn/speech_early.f32"))
            assertNotNull(early)
            assertEquals(0.0078091025f, early!!.probability, 1e-3f)
            assertTrue(!early.complete)

            val full = analyzer.analyze(readFloatAsset("smartturn/speech_full.f32"))
            assertNotNull(full)
            assertEquals(0.98014665f, full!!.probability, 1e-3f)
            assertTrue(full.complete)
        } finally {
            analyzer.close()
        }
    }

    @Test
    fun requestedNnapiMatchesCpuGoldenOrFallsBackToCpu() {
        val audio = readFloatAsset("smartturn/speech_early.f32")
        val cpuAnalyzer = SmartTurnAnalyzer(SmartTurnOrtBackend(modelFile, preferNnapi = false))
        val cpuDecision = try {
            cpuAnalyzer.analyze(audio)
        } finally {
            cpuAnalyzer.close()
        }
        assertNotNull("CPU Smart Turn inference returned null", cpuDecision)

        val nnapiAnalyzer = SmartTurnAnalyzer(SmartTurnOrtBackend(modelFile, preferNnapi = true))
        val nnapiDecision = try {
            nnapiAnalyzer.analyze(audio)
        } finally {
            nnapiAnalyzer.close()
        }
        assertNotNull("NNAPI/fallback Smart Turn inference returned null", nnapiDecision)

        val cpuProbability = cpuDecision!!.probability
        val nnapiProbability = nnapiDecision!!.probability
        assertEquals(cpuProbability, nnapiProbability, 5e-3f)
        assertEquals(cpuDecision.complete, nnapiDecision.complete)
        assertTrue(
            "unexpected provider ${nnapiDecision.activeProvider}",
            nnapiDecision.activeProvider == SmartTurnOrtBackend.PROVIDER_CPU ||
                nnapiDecision.activeProvider == SmartTurnOrtBackend.PROVIDER_NNAPI,
        )
        if (nnapiDecision.activeProvider == SmartTurnOrtBackend.PROVIDER_CPU) {
            assertTrue(
                "CPU provider after preferNnapi must be a real NNAPI fallback",
                nnapiDecision.fellBackFromNnapi,
            )
        }
        // Record which session backend actually ran; this is not a pure-NPU claim.
        android.util.Log.i(
            "SmartTurnInstrumented",
            "CPU=$cpuProbability NNAPI/fallback=$nnapiProbability " +
                "provider=${nnapiDecision.activeProvider} " +
                "fellBack=${nnapiDecision.fellBackFromNnapi}",
        )
    }

    @Test
    fun corruptedModelIsRejectedByVerification() {
        val corrupt = File(context.cacheDir, "corrupt-smart-turn.onnx")
        corrupt.writeBytes(ByteArray(4_096) { 0x7f })
        val result = SmartTurnOrtBackend.verifyModelFile(corrupt)
        assertTrue("corrupt model unexpectedly passed verification", result.isFailure)
        corrupt.delete()
    }

    @Test
    fun wrongOutputShapeIsRejectedByVerification() {
        val wrong = File(context.cacheDir, "wrong-output-smart-turn.onnx")
        InstrumentationRegistry.getInstrumentation().context.assets
            .open("wrong-output-smart-turn.onnx")
            .use { input -> wrong.outputStream().use { output -> input.copyTo(output) } }
        try {
            val result = SmartTurnOrtBackend.verifyModelFile(wrong)
            assertTrue(
                "model with [1,1,2] output unexpectedly passed single-probability validation",
                result.isFailure,
            )
        } finally {
            wrong.delete()
        }
    }

    @Test
    fun modelManagerRemovesAFileThatFailsPostInstallVerification() = kotlinx.coroutines.runBlocking {
        val manager = ModelManager(context)
        // Do not destroy a real user-installed model on a developer device.
        Assume.assumeFalse(manager.isSmartTurnInstalled())
        val directory = manager.modelDir(ModelManager.SMART_TURN_V3_2).apply { mkdirs() }
        val target = File(directory, "smart-turn-v3.2-cpu.onnx")
        target.writeBytes(ByteArray(4_096) { 0x7f })
        manager.refreshInstalled()
        assertTrue(manager.isSmartTurnInstalled())

        val result = manager.verifyInstalledForTesting(ModelManager.SMART_TURN_V3_2)

        assertTrue("corrupt Smart Turn model passed verification", result.isFailure)
        assertTrue("corrupt Smart Turn file was left on disk", !target.exists())
        assertTrue("corrupt Smart Turn is still reported installed", !manager.isSmartTurnInstalled())
        assertTrue(
            "corrupt Smart Turn id is still in installedIds",
            ModelManager.ID_SMART_TURN_V3_2 !in manager.state.value.installedIds,
        )
        directory.deleteRecursively()
        manager.refreshInstalled()
    }
}

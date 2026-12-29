package com.localcaption.app.data.model

import com.localcaption.app.R
import com.localcaption.app.localText

/**
 * The bundled offline ASR model used for a transcription session.
 *
 * @property displayName human readable name shown in the UI
 * @property modelDirName directory name of the model inside the app's model folder
 * @property sampleRate audio sample rate (in Hz) the model expects
 */
enum class AsrModelType(
    private val displayNameRes: Int,
    val modelDirName: String,
    val sampleRate: Int,
) {
    QWEN3_ASR_0_6B_INT8(
        displayNameRes = R.string.asr_qwen,
        modelDirName = "sherpa-onnx-qwen3-asr-0.6b-int8",
        sampleRate = 16_000,
    ),

    SENSE_VOICE_SMALL_INT8(
        displayNameRes = R.string.lang_sensevoice_small_int8_fast_multilingual,
        modelDirName = "sherpa-onnx-sense-voice-small-int8",
        sampleRate = 16_000,
    ),

    PARAFORMER_ZH_SMALL_INT8(
        displayNameRes = R.string.lang_paraformer_zh_small_lightweight_zh_en,
        modelDirName = "sherpa-onnx-paraformer-zh-small-int8",
        sampleRate = 16_000,
    );

    val displayName: String get() = localText(displayNameRes)
}

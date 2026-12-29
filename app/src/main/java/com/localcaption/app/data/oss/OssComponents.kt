package com.localcaption.app.data.oss

import com.localcaption.app.R
import com.localcaption.app.localText

/** Groups shown in the open-source licenses screen. */
enum class OssCategory(val titleRes: Int) {
    ALGORITHM(R.string.oss_algorithms_and_ports),
    INFERENCE(R.string.oss_speech_recognition_and_inference),
    MODELS(R.string.oss_offline_models),
    UI(R.string.oss_interface_and_platform),
    NETWORK_STORAGE(R.string.oss_networking_storage_and_encryption),
    TRANSLATION(R.string.oss_translation),
    TEST_ONLY(R.string.oss_tests_only),
    CLOSED_SOURCE(R.string.oss_proprietary_services),
}

/**
 * One third-party component that is actually shipped in, downloaded by, or used to
 * generate code shipped in this app.
 *
 * Links are intentionally upstream project/license pages. When the exact model license
 * is a custom agreement, [licenseLabel] names that agreement instead of guessing an SPDX
 * identifier.
 */
data class OssComponent(
    val name: String,
    val category: OssCategory,
    val purpose: String,
    val licenseLabel: String,
    val sourceUrl: String,
    val licenseUrl: String? = null,
    val notice: String? = null,
    val licenseText: String? = null,
    val closedSource: Boolean = false,
)

/**
 * Data-driven list for [com.localcaption.app.ui.licenses.OssLicensesScreen].
 *
 * Licenses were checked against upstream repositories/model cards. Where a model uses a
 * custom agreement (SenseVoice / FunASR), the entry points at that agreement instead of
 * claiming a standard license.
 */
object OssComponents {

    private val SMART_TURN_BSD_LICENSE = """
        BSD 2-Clause License

        Copyright (c) 2024-2026, Daily
        All rights reserved.

        Redistribution and use in source and binary forms, with or without
        modification, are permitted provided that the following conditions are met:

        1. Redistributions of source code must retain the above copyright notice, this
           list of conditions and the following disclaimer.

        2. Redistributions in binary form must reproduce the above copyright notice,
           this list of conditions and the following disclaimer in the documentation
           and/or other materials provided with the distribution.

        THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
        AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
        IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
        DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
        FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
        DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
        SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
        CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
        OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
        OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
    """.trimIndent()

    val all: List<OssComponent> get() = listOf(
        // region Algorithm / ported code
        OssComponent(
            name = "Pipecat Smart Turn v3.2",
            category = OssCategory.ALGORITHM,
            purpose = localText(R.string.oss_semantic_endpoint_model_and_reference_implementation_this) +
                localText(R.string.oss_log_mel_feature_extraction_pipeline),
            licenseLabel = "BSD-2-Clause",
            sourceUrl = "https://github.com/pipecat-ai/pipecat",
            licenseUrl = "https://github.com/pipecat-ai/pipecat/blob/main/LICENSE",
            notice = "Copyright (c) 2024-2026, Daily. The Smart Turn model is distributed " +
                "by pipecat-ai on Hugging Face under BSD-2-Clause. This project ports the " +
                "official _whisper_features.py preprocessing; the 400-point mixed-radix " +
                "FFT is a local implementation with no third-party FFT library.",
            licenseText = SMART_TURN_BSD_LICENSE,
        ),
        OssComponent(
            name = "Hugging Face Transformers (Whisper feature extractor reference)",
            category = OssCategory.ALGORITHM,
            purpose = localText(R.string.oss_pipecat_derives_its_whisper_log_mel_implementation) +
                localText(R.string.oss_whisperfeatureextractor_and_audio_utils_the_kotlin_port),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/huggingface/transformers",
            licenseUrl = "https://github.com/huggingface/transformers/blob/main/LICENSE",
            notice = "Portions derived from Hugging Face Transformers, Copyright 2022 The " +
                "HuggingFace Inc. team. Licensed under Apache-2.0. Modified by Daily for " +
                "Pipecat and ported to Kotlin by this project.",
        ),
        // endregion

        // region Inference runtimes
        OssComponent(
            name = "sherpa-onnx",
            category = OssCategory.INFERENCE,
            purpose = localText(R.string.oss_android_runtime_for_offline_speech_recognition_silero),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/k2-fsa/sherpa-onnx",
            licenseUrl = "https://github.com/k2-fsa/sherpa-onnx/blob/master/LICENSE",
        ),
        OssComponent(
            name = "ONNX Runtime",
            category = OssCategory.INFERENCE,
            purpose = localText(R.string.oss_onnx_inference_for_smart_turn_v3_2) +
                localText(R.string.oss_the_native_1_28_2_library_bundled),
            licenseLabel = "MIT",
            sourceUrl = "https://github.com/microsoft/onnxruntime",
            licenseUrl = "https://opensource.org/licenses/MIT",
            notice = "Official ONNX Runtime 1.28.2 Java/JNI bridge extracted from the " +
                "csukuangfj/onnxruntime-libs v1.28.2 Android package by " +
                "tools/make_onnxruntime_jni_aar.py. The bridge AAR deliberately omits " +
                "libonnxruntime.so; the single 1.28.2 core comes from sherpa-onnx. " +
                "Java, JNI and core are all 1.28.2.",
        ),
        // endregion

        // region Models
        OssComponent(
            name = "Smart Turn v3.2 (smart-turn-v3.2-cpu.onnx)",
            category = OssCategory.MODELS,
            purpose = localText(R.string.oss_estimates_the_probability_that_a_speaker_has),
            licenseLabel = "BSD-2-Clause",
            sourceUrl = "https://huggingface.co/pipecat-ai/smart-turn-v3",
            licenseUrl = "https://huggingface.co/pipecat-ai/smart-turn-v3",
            notice = "Pinned revision f766f81d3cfdf7737ac64aad813d91bbfd56bf93; " +
                "SHA-256 2bb026316b14a660486a75b1733cd3fbab8c2fd0314dc9af7be49f8cca967e4f.",
            licenseText = SMART_TURN_BSD_LICENSE,
        ),
        OssComponent(
            name = "Silero VAD",
            category = OssCategory.MODELS,
            purpose = localText(R.string.oss_16_khz_voice_activity_detection_pauses_mark),
            licenseLabel = "MIT",
            sourceUrl = "https://github.com/snakers4/silero-vad",
            licenseUrl = "https://github.com/snakers4/silero-vad/blob/master/LICENSE",
        ),
        OssComponent(
            name = "Qwen3-ASR 0.6B (INT8)",
            category = OssCategory.MODELS,
            purpose = localText(R.string.oss_high_accuracy_offline_speech_recognition_for_chinese),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://huggingface.co/Qwen/Qwen3-ASR-0.6B",
            licenseUrl = "https://huggingface.co/Qwen/Qwen3-ASR-0.6B",
        ),
        OssComponent(
            name = "SenseVoice Small (INT8)",
            category = OssCategory.MODELS,
            purpose = localText(R.string.oss_offline_mandarin_english_japanese_korean_and_cantonese),
            licenseLabel = localText(R.string.oss_model_funasr_model_open_source_license_agreement),
            sourceUrl = "https://huggingface.co/FunAudioLLM/SenseVoiceSmall",
            licenseUrl = "https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE",
            notice = localText(R.string.oss_the_funasr_model_open_source_license_agreement) +
                localText(R.string.oss_see_the_model_card_and_license_for),
        ),
        OssComponent(
            name = "Paraformer-zh Small (INT8)",
            category = OssCategory.MODELS,
            purpose = localText(R.string.oss_fast_lightweight_offline_recognition_for_chinese_and),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://huggingface.co/funasr/paraformer-zh",
            licenseUrl = "https://huggingface.co/funasr/paraformer-zh",
        ),
        OssComponent(
            name = "3D-Speaker (ERES2Net)",
            category = OssCategory.MODELS,
            purpose = localText(R.string.oss_voice_embeddings_for_live_and_offline_speaker),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/modelscope/3D-Speaker",
            licenseUrl = "https://github.com/modelscope/3D-Speaker/blob/main/LICENSE",
        ),
        OssComponent(
            name = "Qwen3.5-0.8B (LiteRT-LM, INT8)",
            category = OssCategory.MODELS,
            purpose = localText(R.string.oss_optional_on_device_model_for_local_llm),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://huggingface.co/Qwen/Qwen3.5-0.8B",
            licenseUrl = "https://huggingface.co/Qwen/Qwen3.5-0.8B",
        ),
        // endregion

        // region UI / platform
        OssComponent(
            name = "AndroidX Core / Activity / Lifecycle / Navigation",
            category = OssCategory.UI,
            purpose = localText(R.string.oss_android_lifecycle_activity_results_compose_navigation_and),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "Jetpack Compose (UI, Material 3, Icons)",
            category = OssCategory.UI,
            purpose = localText(R.string.oss_compose_ui_material_3_components_and_icons),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/compose",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "AndroidX Room",
            category = OssCategory.UI,
            purpose = localText(R.string.oss_local_sqlite_storage_for_sessions_captions_and),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx/releases/room",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "AndroidX DataStore",
            category = OssCategory.UI,
            purpose = localText(R.string.oss_stores_preferences_including_smart_turn_and_nnapi),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx/releases/datastore",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        // endregion

        // region Network / storage / crypto
        OssComponent(
            name = "Kotlin Standard Library & kotlinx.coroutines",
            category = OssCategory.NETWORK_STORAGE,
            purpose = localText(R.string.oss_language_runtime_coroutines_and_flow_streams),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/Kotlin/kotlinx.coroutines",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "OkHttp",
            category = OssCategory.NETWORK_STORAGE,
            purpose = localText(R.string.oss_http_client_for_model_downloads_and_optional),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/square/okhttp",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "Apache Commons Compress",
            category = OssCategory.NETWORK_STORAGE,
            purpose = localText(R.string.oss_streaming_decompression_of_sherpa_onnx_tar_bz2),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://commons.apache.org/proper/commons-compress/",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "AndroidX Security Crypto",
            category = OssCategory.NETWORK_STORAGE,
            purpose = localText(R.string.oss_encrypted_storage_for_online_translation_api_keys),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx/releases/security",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        // endregion

        // region Translation
        OssComponent(
            name = "LiteRT-LM",
            category = OssCategory.TRANSLATION,
            purpose = localText(R.string.oss_runs_the_qwen3_5_0_8b_translation),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/google-ai-edge/LiteRT-LM",
            licenseUrl = "https://github.com/google-ai-edge/LiteRT-LM/blob/main/LICENSE",
        ),
        OssComponent(
            name = "Google ML Kit Translate",
            category = OssCategory.CLOSED_SOURCE,
            purpose = localText(R.string.oss_optional_on_device_translation_with_language_packs),
            licenseLabel = localText(R.string.oss_ml_kit_terms_of_service_proprietary),
            sourceUrl = "https://developers.google.com/ml-kit/vision/translation",
            licenseUrl = "https://developers.google.com/ml-kit/terms",
            notice = localText(R.string.oss_ml_kit_is_a_proprietary_google_sdk) +
                localText(R.string.oss_its_terms_of_service_apply_when_you),
            closedSource = true,
        ),
        // endregion

        // region Test only
        OssComponent(
            name = "JUnit 4",
            category = OssCategory.TEST_ONLY,
            purpose = localText(R.string.oss_jvm_unit_tests_and_android_instrumentation_test),
            licenseLabel = "Eclipse Public License 1.0",
            sourceUrl = "https://github.com/junit-team/junit4",
            licenseUrl = "https://www.eclipse.org/legal/epl-v10.html",
        ),
        OssComponent(
            name = "AndroidX Test (Runner / Rules / Ext JUnit)",
            category = OssCategory.TEST_ONLY,
            purpose = localText(R.string.oss_on_device_integration_tests_for_onnx_runtime),
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/training/testing",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        // endregion
    )
}

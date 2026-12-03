package com.localcaption.app.data.oss

/** Groups shown in the open-source licenses screen. */
enum class OssCategory(val title: String) {
    ALGORITHM("算法与移植代码"),
    INFERENCE("语音识别与推理"),
    MODELS("离线模型"),
    UI("界面与平台"),
    NETWORK_STORAGE("网络、存储与加密"),
    TRANSLATION("翻译"),
    TEST_ONLY("仅测试使用"),
    CLOSED_SOURCE("闭源服务（非开源）"),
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

    val all: List<OssComponent> = listOf(
        // region Algorithm / ported code
        OssComponent(
            name = "Pipecat Smart Turn v3.2",
            category = OssCategory.ALGORITHM,
            purpose = "语义端点检测模型与官方推理/特征提取参考实现；本应用移植了其 Whisper " +
                "log-mel 特征流程。",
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
            purpose = "Pipecat 的 Whisper log-mel 特征实现派生自 Transformers 的 " +
                "WhisperFeatureExtractor / audio_utils；本应用的 Kotlin 移植保留其数学步骤。",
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
            purpose = "离线语音识别、Silero VAD 与说话人嵌入的 Android 原生运行时。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/k2-fsa/sherpa-onnx",
            licenseUrl = "https://github.com/k2-fsa/sherpa-onnx/blob/master/LICENSE",
        ),
        OssComponent(
            name = "ONNX Runtime",
            category = OssCategory.INFERENCE,
            purpose = "Smart Turn v3.2 的 ONNX 推理运行时；Java/JNI 桥接与 " +
                "sherpa-onnx 内置的 1.28.2 原生库同进程共存。",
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
            purpose = "判断当前停顿是否真的说完；输入 [1,80,800] log-mel 特征，输出完成概率。",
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
            purpose = "16 kHz 语音活动检测，产生 300 ms 声学候选端点。",
            licenseLabel = "MIT",
            sourceUrl = "https://github.com/snakers4/silero-vad",
            licenseUrl = "https://github.com/snakers4/silero-vad/blob/master/LICENSE",
        ),
        OssComponent(
            name = "Qwen3-ASR 0.6B (INT8)",
            category = OssCategory.MODELS,
            purpose = "高精度中英等多语种离线语音识别模型。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://huggingface.co/Qwen/Qwen3-ASR-0.6B",
            licenseUrl = "https://huggingface.co/Qwen/Qwen3-ASR-0.6B",
        ),
        OssComponent(
            name = "SenseVoice Small (INT8)",
            category = OssCategory.MODELS,
            purpose = "中/英/日/韩/粤多语种离线识别与情感/事件标签模型。",
            licenseLabel = "模型：FunASR Model Open Source License Agreement；源码：MIT",
            sourceUrl = "https://huggingface.co/FunAudioLLM/SenseVoiceSmall",
            licenseUrl = "https://github.com/modelscope/FunASR/blob/main/MODEL_LICENSE",
            notice = "模型权重使用 FunASR Model Open Source License Agreement，不等同于 " +
                "Apache-2.0；请以模型卡与许可证正文为准。",
        ),
        OssComponent(
            name = "Paraformer-zh Small (INT8)",
            category = OssCategory.MODELS,
            purpose = "轻量快速中文/英文离线识别模型。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://huggingface.co/funasr/paraformer-zh",
            licenseUrl = "https://huggingface.co/funasr/paraformer-zh",
        ),
        OssComponent(
            name = "3D-Speaker (ERES2Net)",
            category = OssCategory.MODELS,
            purpose = "说话人声纹嵌入，用于实时/离线说话人聚类。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/modelscope/3D-Speaker",
            licenseUrl = "https://github.com/modelscope/3D-Speaker/blob/main/LICENSE",
        ),
        OssComponent(
            name = "Qwen3.5-0.8B (LiteRT-LM, INT8)",
            category = OssCategory.MODELS,
            purpose = "可选本地翻译模型；仅在用户选择本地 LLM 翻译时使用。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://huggingface.co/Qwen/Qwen3.5-0.8B",
            licenseUrl = "https://huggingface.co/Qwen/Qwen3.5-0.8B",
        ),
        // endregion

        // region UI / platform
        OssComponent(
            name = "AndroidX Core / Activity / Lifecycle / Navigation",
            category = OssCategory.UI,
            purpose = "Android 生命周期、Activity 结果、Compose Navigation 与兼容层。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "Jetpack Compose (UI, Material 3, Icons)",
            category = OssCategory.UI,
            purpose = "应用全部 Compose 界面、Material 3 组件与图标。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/compose",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "AndroidX Room",
            category = OssCategory.UI,
            purpose = "会话、字幕、说话人的本地 SQLite 持久化。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx/releases/room",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "AndroidX DataStore",
            category = OssCategory.UI,
            purpose = "设置项的本地持久化（包括语义断句和 Smart Turn NNAPI 开关）。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx/releases/datastore",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        // endregion

        // region Network / storage / crypto
        OssComponent(
            name = "Kotlin Standard Library & kotlinx.coroutines",
            category = OssCategory.NETWORK_STORAGE,
            purpose = "应用语言运行时、协程与 Flow 数据流。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/Kotlin/kotlinx.coroutines",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "OkHttp",
            category = OssCategory.NETWORK_STORAGE,
            purpose = "模型下载与可选在线翻译 HTTP 客户端。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/square/okhttp",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "Apache Commons Compress",
            category = OssCategory.NETWORK_STORAGE,
            purpose = "sherpa-onnx 模型 .tar.bz2 归档的流式解压。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://commons.apache.org/proper/commons-compress/",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        OssComponent(
            name = "AndroidX Security Crypto",
            category = OssCategory.NETWORK_STORAGE,
            purpose = "在线翻译 API Key 的本地加密存储。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/jetpack/androidx/releases/security",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        // endregion

        // region Translation
        OssComponent(
            name = "LiteRT-LM",
            category = OssCategory.TRANSLATION,
            purpose = "在设备上加载 Qwen3.5-0.8B 本地翻译模型。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://github.com/google-ai-edge/LiteRT-LM",
            licenseUrl = "https://github.com/google-ai-edge/LiteRT-LM/blob/main/LICENSE",
        ),
        OssComponent(
            name = "Google ML Kit Translate",
            category = OssCategory.CLOSED_SOURCE,
            purpose = "可选的端侧翻译引擎；通过 Google Play 服务下载语言包。",
            licenseLabel = "ML Kit Terms of Service（闭源，非开源）",
            sourceUrl = "https://developers.google.com/ml-kit/vision/translation",
            licenseUrl = "https://developers.google.com/ml-kit/terms",
            notice = "ML Kit 是 Google 的闭源 SDK，不适用 Apache/MIT 等开源许可证；" +
                "仅在使用该翻译引擎时需要接受其服务条款。",
            closedSource = true,
        ),
        // endregion

        // region Test only
        OssComponent(
            name = "JUnit 4",
            category = OssCategory.TEST_ONLY,
            purpose = "JVM 单元测试与部分 Android instrumentation 测试运行器。",
            licenseLabel = "Eclipse Public License 1.0",
            sourceUrl = "https://github.com/junit-team/junit4",
            licenseUrl = "https://www.eclipse.org/legal/epl-v10.html",
        ),
        OssComponent(
            name = "AndroidX Test (Runner / Rules / Ext JUnit)",
            category = OssCategory.TEST_ONLY,
            purpose = "真机/模拟器上的 ONNX Runtime、Smart Turn 与 native 共存 smoke test。",
            licenseLabel = "Apache-2.0",
            sourceUrl = "https://developer.android.com/training/testing",
            licenseUrl = "https://www.apache.org/licenses/LICENSE-2.0",
        ),
        // endregion
    )
}

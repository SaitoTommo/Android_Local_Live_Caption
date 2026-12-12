# Android Local Live Caption

[![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Jetpack Compose](https://img.shields.io/badge/Compose-Material%20You-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![sherpa-onnx](https://img.shields.io/badge/Engine-sherpa--onnx-orange)](https://github.com/k2-fsa/sherpa-onnx)

**默认可完全离线运行**的安卓实时字幕与语音转录工具。语音识别、语义断句、说话人区分与本地翻译均可离线运行；翻译也支持可选在线引擎。支持手机内录与麦克风收音、悬浮字幕、说话人区分、录音回放校对及 SRT、TXT 和原始录音分享。

## 功能亮点

- **双音源采集**：支持 Android 10+ 手机内录（视频、网课、播客、会议）与麦克风收音一键切换。
- **语义断句（Smart Turn v3.2）**：Silero VAD 的约 300 ms 停顿只生成“声学候选”；Smart Turn 用当前轮次最后 8 秒判断是否真的说完。未说完则保留整轮音频，在后续停顿时重新判断；持续沉默约 3 秒、单轮超过内部 10 秒安全上限或停止录音时强制放行。模型缺失/损坏/初始化或推理失败会自动回退到原有 Silero 路径，不会导致完全无字幕。
- **多模型离线推理**：内置「识别引擎」页，支持一键下载或本地导入，支持 **CPU / NNAPI (NPU)** 切换及实时耗时与实时率（RTF）展示。
- **独立的 Smart Turn NPU 开关**：Smart Turn 的 NNAPI 加速与 ASR 的 NNAPI 开关互不影响，默认关闭（CPU 优先）；初始化或运行不兼容时自动回退 CPU。NNAPI 可能只把部分算子放到 NPU/DSP，应用不会宣称“纯 NPU”；首页的“NNAPI（含CPU）”是 session 后端状态，不是硬件占用比例。
- **悬浮字幕窗**：固定高度防遮挡、内部上下滚动回看、四角隐形热区自由缩放、一键最小化为可拖动悬浮球、一键返回主界面。
- **抗 BGM 人声检测**：高级设置中保留 Silero 人声检测阈值（0.20–0.90），可过滤持续背景音乐。
- **说话人管理**：支持实时说话人区分、整段录音离线重识说话人（全局聚类）、合并说话人与批量重命名。
- **校对与重新处理**：历史详情页支持录音回放、字幕同步高亮、点击句子跳转播放和文字校对。可在后台重新识别文字、重新断句或区分说话人，预览后再替换字幕。若要保留原结果，可先创建副本。
- **分享**：在历史详情页或历史列表多选后，点击分享，选择 TXT 文本、SRT 字幕或原始 WAV 录音。
- **翻译（可选）**：字幕先显示原文，译文异步补上；支持 ML Kit 语言包、本地 Qwen3.5-0.8B（LiteRT-LM）、或自接 OpenAI 兼容 / DeepL / Google Translate。悬浮窗、首页和历史详情统一显示“目标语言大字 + 原文小字”，并显示检测到的源语言。
- **开源许可页**：设置 →「关于」→「开源软件与许可」，按类别列出实际集成/下载的模型、运行时与库，逐项显示用途、项目来源和许可证；闭源 ML Kit 会明确标注。
- **系统集成**：状态栏下拉快捷磁贴、桌面长按快捷方式、Material You 动态主题色、悬浮窗与后台保活权限引导。

## 智能断句设置

「设置 → 智能断句」包含：

1. **语义断句（Smart Turn）**：默认开启。显示已启用 / 缺模型 / 缺运行时 / 回退等状态，并提供去「识别引擎」页安装模型的入口。需要 **Smart Turn 模型 + Silero VAD + ONNX Runtime** 三者同时可用。
2. **NPU 加速（NNAPI）**：默认关闭，只控制 Smart Turn，不跟随 ASR 的 NNAPI 开关；语义断句关闭时该项禁用。开启后若 NNAPI 初始化或运行失败会自动回退 CPU。
3. **高级设置（默认折叠）**：人声检测阈值（抗 BGM），范围 0.20–0.90。

「静音断句时长」「句首回溯比例」「单句最长时长」已从界面隐藏。旧 DataStore 键仍保留，用于升级兼容和非语义回退路径；语义路径固定使用内部参数（300 ms 候选停顿、3 秒沉默放行、8 秒模型窗口、0.5 完成阈值、10 秒最长分段），不在界面暴露调参。设置与模型变更在下一次开始字幕会话时生效。

首页会分别显示 **ASR** 与 **断句（Smart Turn）** 的实际运行位置：ASR 使用真实 `activeProvider` / NNAPI 回退 telemetry；Smart Turn 使用独立 telemetry。未运行、未启用、缺模型或回退时不会显示成 NPU；Smart Turn 在首次成功推理前显示“等待候选”，不会提前宣称会话后端。`NNAPI（含CPU）` 表示 ONNX Runtime **session 后端**，不代表纯 NPU，也不代表逐算子 delegate 比例——ORT Java API 不暴露该比例；NNAPI session 可能仍有 CPU 算子。

## 支持的模型

| 模型 | 体积（约） | 说明 |
| :--- | :--- | :--- |
| **Paraformer-zh Small (INT8)** | ~80 MB | 极速中英双语，单句延迟 < 0.1s |
| **SenseVoice Small (INT8)** *(推荐)* | ~250 MB | 中/英/日/韩/粤多语种，速度与准确率最均衡 |
| **Qwen3-ASR 0.6B (INT8)** | ~880 MB | 高精度语音大模型，标点与复杂语境更强 |
| **Silero VAD** | ~2.2 MB | 语音活动检测，产生声学候选端点 |
| **Smart Turn v3.2** | ~8.7 MB | 语义端点确认；官方 ONNX，CPU 默认，可选用 NNAPI |
| **3D-Speaker (ERES2Net)** | ~40 MB | 说话人声纹提取与区分 |
| **Qwen3.5-0.8B (INT8, LiteRT-LM)** | ~920 MB | 可选本地翻译模型，201 种语言，完全离线 |

### Smart Turn v3.2 官方来源与预处理

- 模型固定下载地址（Hugging Face，固定 revision）：
  `https://huggingface.co/pipecat-ai/smart-turn-v3/resolve/f766f81d3cfdf7737ac64aad813d91bbfd56bf93/smart-turn-v3.2-cpu.onnx`
- SHA-256：`2bb026316b14a660486a75b1733cd3fbab8c2fd0314dc9af7be49f8cca967e4f`
- 许可证：BSD-2-Clause（Daily / pipecat-ai）。模型卡：<https://huggingface.co/pipecat-ai/smart-turn-v3>
- 官方参考实现：
  - <https://github.com/pipecat-ai/pipecat/blob/main/src/pipecat/audio/turn/smart_turn/local_smart_turn_v3.py>
  - <https://github.com/pipecat-ai/pipecat/blob/main/src/pipecat/audio/turn/smart_turn/_whisper_features.py>
- 模型输入是 `input_features float32 [1, 80, 800]`，不是 raw PCM；输出已经是完成概率（输出张量名为 `logits`，但数值为概率），应用只做 `probability > 0.5`，不再做 sigmoid。
- 取当前轮次最后 128000 个 16 kHz 采样，不足在开头补零；随后严格复刻 Pipecat `_whisper_features.py`：float32 波形零均值/单位方差归一化（eps `1e-7`）、n_fft 400、hop 160、80 mel Slaney、reflect padding、log10、`max(log, max-8)`、`(x+4)/4`，得到 `[80, 800]`。400 点 FFT 使用自实现混合基 FFT，不依赖第三方 FFT 库。
- 模型下载后校验 SHA-256；本地导入后会用 ONNX Runtime 实际加载并验证输入 `[batch,80,800]` / float32 输出，验证失败不会标记为已安装。

### ONNX Runtime 与 NNAPI 说明

- `sherpa-onnx-2.0.2.aar` 内置的 `libonnxruntime.so` 是 **1.28.2**。Maven Central 没有 1.28.2 的 `onnxruntime-android`，因此本仓库不使用 Maven 上的 ORT 依赖，而是从 sherpa 官方构建使用的完整 1.28.2 Android 包生成一个可复现的 **Java/JNI-only** bridge AAR：
  - 来源：`https://github.com/csukuangfj/onnxruntime-libs/releases/download/v1.28.2/onnxruntime-android-1.28.2.zip`
  - 归档 SHA-256：`01518867f78241138b6aa25925802e843a4fa9085af8d303d49e35bbb52aff4d`
  - 生成脚本：`tools/make_onnxruntime_jni_aar.py`
  - 产物：`app/libs/onnxruntime-android-1.28.2-jni-only.aar`，只含官方 1.28.2 `classes.jar` 与 `libonnxruntime4j_jni.so`，**不含** `libonnxruntime.so`；当前产物 SHA-256 为 `90ddee7999c635730d87b854579d77f02b85c3f734d229a8a9acd0d37caa3d5b`。
  - 打包验证：`python tools/verify_onnxruntime_packaging.py` 会检查 bridge AAR、APK 中 core/JNI 的哈希与数量，确保 Java/JNI/core 均为 1.28.2 且 APK 只有一个 core。
  - 因此 Java classes、JNI 桥、native core 三者均为 1.28.2；APK 中只有一个 core，来自 sherpa AAR，没有混入其他版本的 class/JNI。
- Smart Turn session 在整个采集会话中复用，关闭时释放；执行模式为顺序执行、inter-op 1、intra-op 1。
- NNAPI 是独立执行路径：初始化失败自动 CPU；若 NNAPI session 已创建但运行不兼容，会重建 CPU session 并重试一次。所有路径都记录实际 provider、特征耗时、ORT 耗时及 p50/p95。

## 快速安装

前往 [Releases](https://github.com/SaitoTommo/Android_Local_Live_Caption/releases) 下载最新的 arm64 APK 安装（需 Android 10+ / `arm64-v8a`），打开后在 **「识别引擎」** 下载所需模型即可离线使用。Smart Turn 模型从 Hugging Face 下载；ASR / Silero / 说话人模型从 GitHub Releases 下载。国内网络可能需要代理。

## 从源码构建

1. 克隆仓库：
   ```bash
   git clone https://github.com/SaitoTommo/Android_Local_Live_Caption.git
   ```
2. 从 [k2-fsa/sherpa-onnx Releases](https://github.com/k2-fsa/sherpa-onnx/releases) 下载 Android AAR（如 `sherpa-onnx-2.0.2.aar`）放入 `app/libs/`。本仓库已包含可复现的 `onnxruntime-android-1.28.2-jni-only.aar`；如需重建，运行 `python tools/make_onnxruntime_jni_aar.py`（会校验官方归档 SHA-256）。
3. 使用 Android Studio 打开构建，或运行（JDK 17+，Gradle 8.14）：
   ```bash
   gradle :app:testDebugUnitTest :app:assembleDebug
   ```
4. 真机/模拟器上的 ONNX Runtime、Smart Turn 与 sherpa native 共存 smoke test：
   ```bash
   gradle :app:connectedDebugAndroidTest
   ```
   官方 Smart Turn 模型作为 **test-only asset** 放在 `app/src/androidTest/assets/`，不会打进正式 APK。

### 测试覆盖

- JVM：Whisper 特征 golden（来自官方 Pipecat Python 对固定样本的实际输出）、预处理边界、Smart Turn 分析器、语义端点状态机（完成/继续/二次停顿/3 秒超时/最长分段/flush/reset/异常回退）、设置 sanitize、模型目录固定 URL/SHA。
- Instrumented：ORT JNI 与 sherpa native 同进程加载、官方 Smart Turn 模型加载/真实推理、NNAPI 或 CPU 回退、损坏模型拒绝。
- 性能目标：真机 Smart Turn 特征 + ORT p95 ≤ 100 ms（30–50 ms 为优化目标）；首页/日志提供特征与 ORT 的 p50/p95，以及音频队列丢块计数。

> 注：极少数禁止音频捕获（`allowAudioPlaybackCapture="false"`）的 DRM 应用受系统限制无法内录，可切换至麦克风模式。

## 第三方许可

设置 →「关于」→「开源软件与许可」列出了应用实际使用的模型、推理运行时和开源库，包括 Smart Turn v3.2、Silero VAD、sherpa-onnx、ONNX Runtime、AndroidX/Compose、Room、DataStore、Kotlin/协程、OkHttp、Apache Commons Compress、LiteRT-LM 等，并逐项提供项目/许可证链接。移植的 Pipecat Whisper 特征代码保留 Daily BSD-2-Clause 与 Hugging Face Transformers Apache-2.0 notice。ML Kit 是闭源服务，单独标注为 ML Kit Terms of Service，不按开源许可证描述。仓库根目录另有 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 便于分发时附带。

## 致谢

[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) · [Pipecat / Smart Turn v3](https://github.com/pipecat-ai/pipecat) · [ONNX Runtime](https://github.com/microsoft/onnxruntime) · [Qwen3-ASR](https://github.com/QwenLM/Qwen3-ASR) · [SenseVoice](https://github.com/FunAudioLLM/SenseVoice) · [FunASR](https://github.com/modelscope/FunASR) · [Silero VAD](https://github.com/snakers4/silero-vad) · [3D-Speaker](https://github.com/modelscope/3D-Speaker)

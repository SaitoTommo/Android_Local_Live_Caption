# Android Local Live Caption

安卓实时字幕与录音转写工具。支持手机内录和麦克风收音，装好模型后即可离线识别、断句、区分说话人和翻译。

**[下载最新版 APK](https://github.com/SaitoTommo/Android_Local_Live_Caption/releases/latest)** · Android 10 及以上 · `arm64-v8a`

## 快速上手

1. 安装 APK，打开「识别引擎」，下载或导入语音识别模型。首次使用推荐 SenseVoice Small，支持普通话、粤语、英语、日语和韩语。
2. 在首页选择「手机内录」或「麦克风」，按提示授权并开始识别。部分应用禁止内录，遇到这种情况可改用麦克风。
3. 需要跨应用查看字幕时，开启悬浮窗。可拖动、缩放、滚动回看或最小化为悬浮球。

## 主要功能

- **智能断句**　Smart Turn 根据语义判断一句话是否说完，减少短暂停顿造成的误切分。
- **说话人区分**　实时标注不同说话人，录音结束后可合并或重命名。
- **双语字幕**　支持 ML Kit 和本地 Qwen 翻译，也可选用在线翻译服务。启用在线翻译后，待翻译文本会发送给所选服务。
- **回放与校对**　点击字幕跳转到对应录音位置，可直接修改文字。
- **重新处理**　在历史详情页重新识别文字、断句或区分说话人，预览确认后替换字幕。想保留原结果，可先创建副本。
- **分享**　在详情页或历史列表多选后，点击「分享」，选择 TXT 文本、SRT 字幕或原始 WAV 录音。

## 从源码构建

克隆仓库后，从 [sherpa-onnx Releases](https://github.com/k2-fsa/sherpa-onnx/releases) 下载 `sherpa-onnx-2.0.2.aar`，放入 `app/libs/`。使用 Android Studio 打开项目，或在项目根目录运行以下命令（JDK 17+、Gradle 8.14）。

```bash
gradle :app:testDebugUnitTest :app:assembleDebug
```

## 许可

[项目许可证](LICENSE) · [第三方许可声明](THIRD_PARTY_NOTICES.md)

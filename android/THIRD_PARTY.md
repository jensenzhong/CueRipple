# Android 第三方说明

- [星愿提词](https://github.com/ArcticLuckyStar/starwish-teleprompter) 由北极幸运星 Arctic Lucky Star 开发，沿用 [MIT](../LICENSE)。Android 版使用拼音表、测试样稿及移植的跟读对齐逻辑。
- [Zipformer 中文流式识别模型](https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-zh-int8-2025-06-30) 由 csukuangfj 发布，模型页标记为 Apache-2.0。Android 安装包包含原始编码器、解码器、连接器和词表，校验值见 [模型清单](../windows/download_models.py)。
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) 使用 Apache-2.0。[ONNX Runtime](https://github.com/microsoft/onnxruntime/blob/main/LICENSE) 使用 MIT。
- [AndroidLiquidGlass / Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) 由 Kyant 开发，随包提供 [许可文本](app/src/main/assets/licenses/backdrop.txt)。
- [AndroidX](https://android.googlesource.com/platform/frameworks/support/)、[Kotlin](https://github.com/JetBrains/kotlin) 和 [Gradle](https://github.com/gradle/gradle) 采用 Apache-2.0，完整依赖版本见 [版本目录](gradle/libs.versions.toml)。

各组件遵循各自许可。Windows 版另见 [第三方许可](../windows/第三方许可.txt)。

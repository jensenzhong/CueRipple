# Android 架构与数据流

[项目首页](../../README.md) · [本地构建与测试](../../android/README.md#电脑构建与检验) · [贡献指南](../../CONTRIBUTING.md)

声漾提词复用星愿提词的[拼音表](../../web/static/pinyin-map.js)和[跟读示例](../../tests/audio/demo.txt)，将[桌面版对齐算法](../../frontend-src/03-align.js)移植到 Kotlin。编辑器、系统悬浮窗、相机和相册保存都在 Android 端实现。两端各自保存稿件，当前没有跨设备同步。

## 一段话如何带动阅读线

```mermaid
flowchart TD
    A["输入文字或导入文件"] --> B["Room 本地稿件库"]
    B --> C["ScriptFollower 文稿对齐"]
    B --> D["ReadingSurface 排版与阅读线"]
    E["手机麦克风"] --> F["AudioRecord 采集"]
    F --> G["Zipformer 本机识别"]
    G --> C
    C -->|"原稿位置"| D
    D --> H["悬浮提词"]
    D --> I["应用内拍摄提词"]
    F -->|"仅录制时"| J["临时音频"]
    K["CameraX 摄像头"] --> L["临时视频"]
    J --> M["音画合成"]
    L --> M
    M --> N["系统相册 MP4"]
```

1. [编辑器](../../android/app/src/main/java/com/starwish/teleprompter/MainActivity.kt)在停止输入约 900 毫秒后自动保存，进入拍摄或悬浮前再保存一次。两条路径都按稿件编号读取正文。
2. [麦克风](../../android/app/src/main/java/com/starwish/teleprompter/speech/Microphone.kt)每次读取约 20 毫秒单声道音频。拍摄优先请求内置麦克风和 48 kHz，初始化不支持时尝试 16 kHz。试读和悬浮不写录音文件。
3. [识别引擎](../../android/app/src/main/java/com/starwish/teleprompter/speech/VoiceEngine.kt)将采样率交给 Sherpa，模型使用 16 kHz 特征。录制时先写音频，再将数据放入有界识别队列。队列满时舍弃最旧的待识别帧，降低积压对跟读的影响。
4. [文稿对齐](../../android/app/src/main/java/com/starwish/teleprompter/speech/ScriptFollower.kt)把数字、全角字符等统一后，在当前位置前 32 个、后 120 个可读字符范围内匹配最近的识别文本。大跨度跳读和向后移动需要更多匹配证据。对齐结果映射回带标点的原稿位置。
5. [阅读区](../../android/app/src/main/java/com/starwish/teleprompter/overlay/ReadingSurface.kt)按窗口宽度分行，把目标行移到阅读线。手动点字时会重置识别上下文，避免此前排队的结果把位置拉回去。

## 按功能找代码

| 需要修改 | 从这里开始 | 验证重点 |
| --- | --- | --- |
| 导入和保存 | [ScriptImporter](../../android/app/src/main/java/com/starwish/teleprompter/importer/ScriptImporter.kt) · [ScriptDatabase](../../android/app/src/main/java/com/starwish/teleprompter/data/ScriptDatabase.kt) | 中文编码、同名导入、段落与长度上限 |
| 悬浮交互 | [OverlayPanel](../../android/app/src/main/java/com/starwish/teleprompter/overlay/OverlayPanel.kt) · [OverlayPlayback](../../android/app/src/main/java/com/starwish/teleprompter/overlay/OverlayPlayback.kt) | 暂停、跳段、静音恢复与过期回调 |
| 镜头与画质 | [CameraSession](../../android/app/src/main/java/com/starwish/teleprompter/camera/CameraSession.kt) · [FocusPreview](../../android/app/src/main/java/com/starwish/teleprompter/camera/FocusPreview.kt) | 镜像坐标与镜头能力回退 |
| 分段与成片 | [Studio](../../android/app/src/main/java/com/starwish/teleprompter/camera/Studio.kt) · [VideoSegment](../../android/app/src/main/java/com/starwish/teleprompter/camera/VideoSegment.kt) · [Gallery](../../android/app/src/main/java/com/starwish/teleprompter/camera/Gallery.kt) | 取消倒计时、音画同步、重试与续录位置 |

### 收音与相册

应用内录像由 CameraX 只录画面，共享的 AudioRecord 提供识别和成片声音。停止后对齐音频起点，按用户设置的音量编码为 AAC，再与画面合成为 MP4。提词框和阅读线属于界面层，视频轨道不包含它们。

点「分段保存」后，文件写入相册成功才递增段号并保留位置。保存失败时可在当前页面重试，确认退出会丢弃失败片段。第三方相机独立管理麦克风，系统可将悬浮输入静音，应用无法保证双方一直收到声音。

### 如何核对演示

[首页动图](follow.gif)将[示例稿](../../tests/audio/demo.txt)中的长句换行，再把[离线识别记录](../../android/app/src/test/resources/zipformer-demo.txt)依次交给 Android 对齐器与悬浮窗绘制。动画为便于观看调整了回放速度，不能用来测量识别延迟。编辑和拍摄截图使用示例数据，拍摄背景与音量均为模拟值。

修改算法后可先运行 [PrompterTest](../../android/app/src/test/java/com/starwish/teleprompter/PrompterTest.kt) 与 [ReadingStageTest](../../android/app/src/test/java/com/starwish/teleprompter/ReadingStageTest.kt)。在 Issue 或拉取请求中请使用可公开的短句复现，避免附上私人文稿、录音或设备标识。

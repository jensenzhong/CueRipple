# 声漾提词 · CueRipple

**你说到哪，文字就跟到哪。** 声漾提词是一款 Android 中文离线提词器。你可以把稿子悬浮在相机上方，也可以在应用里边读边拍。读快一点、停下来或重读一句，提词窗会跟着你的声音调整位置。

**[下载 Android 1.0.1 安装包](https://github.com/jensenzhong/CueRipple/releases/download/v1.0.1/CueRipple-arm64-v1.0.1.apk)**　·　[发布说明与校验文件](https://github.com/jensenzhong/CueRipple/releases/tag/v1.0.1)　·　[使用指南](android/README.md)　·　[架构与开发](docs/android/ARCHITECTURE.md)

Android 8 及以上 · ARM64 · 189.65 MiB · 内置中文模型 · 无需账号或联网

从「梦之提词」升级时，请直接覆盖安装。卸载会清除手机里的稿件。

<p align="center">
  <img src="docs/android/follow.gif" width="460" alt="悬浮跟读演示，阅读线固定在窗口上部，已读文字淡出，下一句随进度上移">
</p>

<p align="center"><sub>用「星愿提词」示例稿回放 53 次离线识别结果，演示阅读线、已读淡化和进度变化。<a href="docs/android/standard.png">查看静态图</a></sub></p>

## 第一次使用

1. **准备稿件。** 打开应用试读默认稿，或导入 TXT、Markdown、Word（.docx）。修改会自动保存到手机。
2. **选择拍摄方式。** 用系统相机或直播应用时，点「开启悬浮」。需要同时录下人声并跟读，点「语音拍摄」。
3. **先试读，再开拍。** 调整字号、音量和阅读线。开拍自动收起调节栏。「分段保存」会生成独立视频，下一段从刚才的阅读位置继续。

| 写稿 | 试读调音 | 沉浸录制 |
| :---: | :---: | :---: |
| [![本地稿件编辑和悬浮入口](docs/android/editor.png)](docs/android/editor.png) | [![试读时调节字号、阅读线和成片音量](docs/android/practice.png)](docs/android/practice.png) | [![录制中显示段号、计时、收音状态与分段保存](docs/android/studio.png)](docs/android/studio.png) |

以上为 Android 界面预览，使用虚构稿件、示例音量和渐变取景背景。录制时文字、按钮和阅读线不会出现在成片里。

## 用自己的相机拍

悬浮窗可以拖到镜头附近。**标准**模式下点字定位，拖动右下角调大小。点「沉浸」隐藏工具栏，点「歌词」只保留窄条正文。拖动歌词可移位，轻点正文返回标准模式。

| 沉浸模式 | 歌词小窗 |
| :---: | :---: |
| ![隐藏工具栏的沉浸提词窗](docs/android/immersive.png) | ![保留阅读线的歌词式小窗](docs/android/lyrics.png) |

**第三方相机可能独占麦克风。** 正式拍摄前请先录几秒并回放，确认视频有人声。遇到静音可以切换「匀速滚动」，它无需麦克风。无障碍语音悬浮是可选实验功能，默认关闭，无法保证同时收音。

## 在应用里拍

- 轻点画面对焦和测光。前置镜像、美颜、变焦与前后镜头切换均可在拍摄页设置。
- 「画面」里可设置画幅、分辨率、目标帧率和倒计时。实际可用组合取决于设备与镜头。
- 优先使用内置麦克风。一次采集同时用于本地识别和成片录音，调节成片音量不会改变识别输入。试读不保存音视频。
- 每段单独保存到系统相册，支持回看。分段不会自动拼接。

## 资料与贡献

| 想了解什么 | 入口 |
| --- | --- |
| 安装、权限、拍摄与常见问题 | [Android 使用指南](android/README.md) · [版本记录](CHANGELOG.md) |
| 语音怎么跟上稿件、如何构建 | [架构与数据流](docs/android/ARCHITECTURE.md) · [本地构建](android/README.md#电脑构建与检验) |
| 报告问题或提交改进 | [提交 Issue](https://github.com/jensenzhong/CueRipple/issues/new) · [贡献指南](CONTRIBUTING.md) |
| 使用 Windows 桌面版 | [星愿提词上游仓库](https://github.com/ArcticLuckyStar/starwish-teleprompter) · [桌面版说明](docs/WINDOWS.md) |

## 致谢与许可

声漾提词由 [jensenzhong](https://github.com/jensenzhong) 独立维护，基于北极幸运星 Arctic Lucky Star 的 [星愿提词](https://github.com/ArcticLuckyStar/starwish-teleprompter) 开发。感谢原作者开源桌面端的文稿对齐逻辑、拼音表和测试样稿。Android 版在 Kotlin 中移植了跟读算法，并新增手机端稿件库、悬浮窗和拍摄流程。

源代码沿用 [MIT 许可](LICENSE)，保留上游版权声明和提交历史。语音模型与其他组件遵循[各自的许可](android/THIRD_PARTY.md)。

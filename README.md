# 声漾提词 · CueRipple

**用手机拍口播，你说到哪，稿子就跟到哪。** 中文语音识别在手机上完成，停下来换口气，稿子也会等你。无需注册，断网也能用。

**[下载 Android 安装包](https://github.com/jensenzhong/CueRipple/releases/download/v1.0.1/CueRipple-arm64-v1.0.1.apk)**　·　[安装与升级](android/README.md#安装与升级)　·　[发布说明与校验文件](https://github.com/jensenzhong/CueRipple/releases/tag/v1.0.1)

v1.0.1 · Android 8 及以上 · ARM64 · 约 190 MiB，含离线模型

<p align="center">
  <a href="android/docs/images/standard.png"><img src="android/docs/images/follow.gif" width="460" alt="悬浮跟读演示。阅读线保持固定，读过的字逐渐淡出，下一句随语速上移"></a>
</p>

<p align="center"><sub>示例稿跟读回放 · 阅读线固定，读过的字逐渐淡出。<a href="android/docs/images/standard.png">查看静态图</a></sub></p>

## 录第一段口播

1. **准备稿件**　在首页写稿，或导入 Word（.docx）、TXT、Markdown 文件。修改会自动保存在手机上。
2. **试读几句**　点「语音拍摄」里的「试读」，把提词框拖到镜头附近，调整字号、阅读线和录音音量。
3. **开始拍摄**　开拍后调节栏自动收起。点「分段保存」可以休息一下，再从上次读到的位置继续。每段视频单独存入相册。

| 写稿 | 试读 | 录制 |
| :---: | :---: | :---: |
| [![编辑本地稿件](android/docs/images/editor.png)](android/docs/images/editor.png) | [![调节阅读线与成片音量](android/docs/images/practice.png)](android/docs/images/practice.png) | [![录制时查看段号、计时与收音状态](android/docs/images/studio.png)](android/docs/images/studio.png) |

界面预览使用虚构稿件、模拟音量和取景背景。拍摄时，提词文字、阅读线和按钮都不会录进视频。

## 用系统相机或直播应用

在首页点「开启悬浮」，再打开相机或直播应用。标准模式下可点字定位，拖动右下角调整窗口大小。点「沉浸」可隐藏工具栏，点「歌词」只保留一条可拖动的窄窗。

| 沉浸模式 | 歌词小窗 |
| :---: | :---: |
| ![隐藏工具栏的沉浸提词窗](android/docs/images/immersive.png) | ![保留阅读线的歌词小窗](android/docs/images/lyrics.png) |

**先试录几秒，回放确认有人声。** 部分相机会独占麦克风。需要同时录下人声并语音跟读，建议使用应用内的「语音拍摄」。继续用系统相机时，可切到无需麦克风的「匀速滚动」。

## 使用与开发

- [Android 使用指南](android/README.md) · [版本记录](CHANGELOG.md) · [反馈问题](https://github.com/jensenzhong/CueRipple/issues/new)
- [Android 源码](android/) · [构建与测试](android/README.md#电脑构建与检验) · [跟读原理与代码导览](android/docs/ARCHITECTURE.md) · [参与贡献](CONTRIBUTING.md)

## 项目来源与许可

声漾提词由 [jensenzhong](https://github.com/jensenzhong) 独立维护，基于北极幸运星 Arctic Lucky Star 的[星愿提词](https://github.com/ArcticLuckyStar/starwish-teleprompter)开发。Android 版用 Kotlin 移植了桌面版的跟读算法，复用拼音表和测试样稿，并增加手机端稿件库、悬浮窗和拍摄功能。

[星愿提词 Windows 源码与说明](windows/) · [MIT 许可](LICENSE) · [第三方组件与模型许可](android/THIRD_PARTY.md)

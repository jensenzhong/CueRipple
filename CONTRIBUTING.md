# 参与声漾提词开发

欢迎[反馈问题](https://github.com/jensenzhong/CueRipple/issues/new)或提交改进。反馈时请附上手机型号、系统版本、应用版本、复现步骤和预期结果。涉及悬浮收音时请注明相机或直播应用，并说明回放视频是否有人声。请勿上传私人稿件、录音、密钥或设备标识。

## 从哪里开始

| 目标 | 入口 |
| --- | --- |
| 改进手机端 | [Android 工程](android/) · [模块与数据流](android/docs/ARCHITECTURE.md) |
| 核对识别和对齐 | [拼音表](windows/web/static/pinyin-map.js) · [示例稿](windows/tests/audio/demo.txt) · [离线识别记录](android/app/src/test/resources/zipformer-demo.txt) |
| 查阅原始桌面实现 | [Windows 源码与开发说明](windows/README.md) · [上游仓库](https://github.com/ArcticLuckyStar/starwish-teleprompter) |

## 提交前检查

请克隆完整仓库，从 `main` 创建分支，每次提交聚焦一项改动。用 Android Studio 打开 `android/`。Android 构建和测试会读取 `windows/` 下的拼音表和示例稿，无需安装桌面端依赖。

在 `android/` 目录运行以下检查。Windows 用户可将 `./gradlew` 替换为 `.\gradlew.bat`。

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease
```

单元测试和静态检查可以跳过模型下载。要打包带语音跟读的 APK，请按[构建与检验](android/README.md#电脑构建与检验)准备模型并检查安装包。涉及跟读、悬浮交互或分段录制的改动，请尽量附上回归测试和实测结果。

修改桌面前端时，在 `windows/` 下运行 `python tools/build_web.py` 重新生成 `web/index.html`。桌面端日志位于 `%LOCALAPPDATA%\Xingyuan\logs\app.log`，分享前请移除个人信息。

## 维护者发布流程

1. 在 [Android 构建配置](android/app/build.gradle.kts) 中递增 `versionCode`，同步更新 `versionName`、[更新日志](CHANGELOG.md)和下载链接。
2. 为通过检查的提交创建带说明的 `v<versionName>` 标签。保留已有标签和发布包，修订时使用新版本号。
3. 用正式发布签名签署 release 构建，核对签名历史、版本、权限、离线模型和 16 KB 对齐。将 ARM64 安装包与 SHA-256 校验文件附到 GitHub Release，预览版标为预发布。签名材料仅在发布者本地保管。

提交贡献即表示同意按本项目的 [MIT 许可](LICENSE)授权。

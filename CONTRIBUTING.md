# 参与贡献

## 声漾提词 · CueRipple for Android

在 `main` 基础上创建功能或修复分支，按独立改动提交。涉及跟读或分段录制时可先看[模块说明](docs/android/ARCHITECTURE.md)，尽量补上可复现的自动化测试。提交前请按 [Android 文档](android/README.md) 运行测试和静态检查。报告问题时附系统版本、App 版本和复现步骤，并隐藏私人稿件、录音和设备标识。

Android 版本以 `android/app/build.gradle.kts` 为准。每次发版递增 `versionCode`，更新 `versionName` 和 [更新日志](CHANGELOG.md)。为通过检查的提交创建带说明的 `v<versionName>` 标签，例如 `v1.0.0`。预览版在 GitHub Releases 标记为预发布。正式版用 release 构建和发布签名，核对签名历史、版本、权限、离线模型与 16 KB 对齐，附 ARM64 安装包与 SHA-256 校验文件。保留旧标签，修订时发布新版本。签名材料仅在发布者本地保管。

## 星愿提词 Windows

感谢你关注星愿提词。提交 Issue 或 Pull Request 前，请先确认问题可以在本地复现，并尽量附上：

- Windows 版本、应用版本 / Build；
- 复现步骤、预期结果和实际结果；
- 相关日志：`%LOCALAPPDATA%\Xingyuan\logs\app.log`；
- 如涉及界面问题，可附截图（请先移除稿件中的隐私内容）。

## 开发

```bat
python -m venv .venv
.venv\Scripts\python.exe -m pip install -r requirements.txt
.venv\Scripts\python.exe download_models.py
.venv\Scripts\python.exe tools\build_web.py
.venv\Scripts\python.exe desktop.py
```

提交代码时请保持现有代码风格，前端源码修改后运行 `tools/build_web.py` 重新生成 `web/index.html`。请勿提交模型权重、运行产物、个人数据和日志。

## 许可

提交贡献即表示同意按本项目的 MIT License 授权。

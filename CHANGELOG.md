# 更新日志

## Android · 声漾提词（CueRipple）

### [v1.0.1](https://github.com/jensenzhong/CueRipple/releases/tag/v1.0.1) · versionCode 12

- 「梦之提词」更名为「声漾提词」，英文项目名为 CueRipple。同步更新桌面名称、首页、悬浮通知、无障碍服务名称和示例图。
- Android 10 及以上将新视频保存到 Movies/声漾提词。旧视频保留在原目录。
- 沿用 1.0.0 的应用标识、签名和稿件数据库。升级时请直接覆盖安装，避免卸载造成稿件丢失。

### [v1.0.0](https://github.com/jensenzhong/CueRipple/releases/tag/v1.0.0) · versionCode 11

- 首个 Android 正式版。保留 Alpha 10 的离线跟读、三种悬浮样式、语音拍摄、试读调音、分段续录和本地稿件管理。
- 启用正式发布签名，保留 Alpha 10 证书的升级记录。应用标识、稿件数据库和权限列表保持不变。
- 新增示例界面、跟读动图和[架构说明](android/docs/ARCHITECTURE.md)，将上游 [Windows 说明](windows/README.md) 单独归档。
- 第三方应用同时收音仍取决于系统和相机策略。无障碍语音悬浮为可选实验功能。

### [v1.0.0-alpha10](https://github.com/jensenzhong/CueRipple/releases/tag/v1.0.0-alpha10) · versionCode 10

- 应用内试读使用标准模式，倒计时和录制自动进入沉浸模式。拍摄和跨应用悬浮都可以切换歌词小窗，保留阅读线与当前位置。
- 增加点按对焦测光、镜头支持的画质与目标帧率、可取消倒计时。分段独立保存，成功后可从当前进度续录。
- 试读可查看收音来源、音量条和静音提示，调整成片音量。应用内优先使用手机内置麦克风和 48 kHz 单声道，原音为默认值。
- 拆分镜头会话、对焦、录像分段、录制控件与麦克风采集。收音或识别中断时尝试保存可用的音视频。
- 电脑端覆盖模式切换、分段进度、镜像点按位置、画质回退、音量和采样率。手机端拍摄及第三方相机并发收音仍待验证。

### [v1.0.0-alpha09](https://github.com/jensenzhong/CueRipple/releases/tag/v1.0.0-alpha09) · versionCode 9

- 首次公开 Android 源码，保留上游 Windows 版的提交历史。
- 加入可选的无障碍语音悬浮、系统静音与无输入提示，收到音频后自动继续跟读。第三方相机并发收音仍需真机验证。
- 保留本地稿件、DOCX 导入、可调阅读线及应用内拍摄。42 项单元测试通过。

### 早期本机预览版

- Alpha 08 精简安装包，保留离线 Zipformer，合并相机和悬浮窗的部分提词逻辑。
- Alpha 07 增加镜像、画幅、变焦、美颜与提词框调整。

早期预览版仅有本地构建记录，未补建对应源码标签。

[查看星愿提词 Windows 版本记录](windows/CHANGELOG.md)

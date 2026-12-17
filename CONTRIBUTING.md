# Contributing / 贡献指南

欢迎提交 Issue 和 Pull Request，帮助让 HyperOS 2 上的贴贴分享更稳定。

## 反馈问题

- 先搜索已有 Issue，避免重复。
- 请提供：
  - 手机型号、HyperOS / Android 版本；
  - LSPosed 版本；
  - 模块版本；
  - 小米互传 / Mi Connect / 设备互联版本；
  - 复现步骤、预期结果与实际结果。
- 涉及 NFC 或贴贴分享时，请附上 `TapShareOS2`、`TapShareT4t`、`NfcDispatcher` 相关日志。
- 发送/分享页问题请注明是否已启用“文件管理”作用域，并附上 `TapShareManager`、`TapShareFileWrapper` 日志。
- 公开日志前请删除：设备序列号、设备 ID、advdata、账号、手机号、邮箱等隐私信息。
- 不要上传小米官方 APK、framework JAR、firmware 或其他专有二进制文件。

## 提交代码

- Fork 仓库，从 `main` 创建分支。
- 保持改动聚焦，不要把无关的格式化或重构混进同一个 PR。
- 构建方式见 README 的“构建”章节；`libs/xposed-api-82.jar` 不随仓库提供。
- 不要提交：`build/`、APK / idsig、`debug.keystore`、Xposed API jar、日志或任何凭据。
- 涉及 NFC/T4T 钩子的改动必须在真机上实测，并在 PR 中写明测试设备、系统版本、组件版本和测试结果。
- UI 改动请附上 Material 3 浅色 / 深色截图。
- 保持 Java 8 与现有手工构建方式的兼容性，避免引入不必要的依赖。

## 许可

- 本项目源码采用 **GNU General Public License v3.0（GPLv3 / GPL-3.0-only）** 授权，见 [LICENSE](LICENSE)。
- 提交 Pull Request 即表示你确认拥有该贡献的版权，并同意以 GPL-3.0-only 许可将其贡献给本项目。
- 第三方代码或素材必须在许可兼容并已在 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 注明的情况下提交。
- 无需签署 CLA；请不要提交无法按 GPLv3 再许可的代码。

## 其他

- 不要在 Issue、PR、commit 或日志中放置密钥、token、设备标识或个人隐私。
- 中文或英文交流均可。

## English summary

Issues and pull requests in English are welcome. Please include the device, OS/LSPosed
versions, module and Xiaomi component versions, reproduction steps, and relevant logs
with serial numbers, device IDs, advdata, and account information removed. Do not attach
Xiaomi proprietary APKs or framework jars. By submitting a pull request you confirm that
you own the contribution and agree to license it under GPL-3.0-only.
